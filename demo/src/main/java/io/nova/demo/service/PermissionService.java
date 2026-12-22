package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.demo.data.Entities.SysMenu;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.dto.Dtos.MenuTreeNode;
import io.nova.demo.support.DemoConfig;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** 权限快照缓存与限流。缓存 key 带全局版本号，角色/菜单变更时 INCR 版本号即整体失效。 */
@Component
public class PermissionService {

  private record Snapshot(List<String> permCodes, List<MenuTreeNode> menuTree) {}

  private static final class Entry {
    final long version;
    final long expiresAt;
    final Snapshot value;

    Entry(long version, long expiresAt, Snapshot value) {
      this.version = version;
      this.expiresAt = expiresAt;
      this.value = value;
    }
  }

  private final SqlRepo repo;
  private final long cacheTtlSeconds;
  private final AtomicLong version = new AtomicLong();
  private final Map<Long, Entry> cache = new ConcurrentHashMap<>();
  private final Map<String, Deque<Long>> rateBuckets = new ConcurrentHashMap<>();

  public PermissionService(SqlRepo repo, DemoConfig config) {
    this.repo = repo;
    this.cacheTtlSeconds = config.permissionCacheTtlSeconds();
  }

  public List<String> permCodes(long userId) {
    return snapshot(userId).permCodes();
  }

  public List<MenuTreeNode> menuTree(long userId) {
    return snapshot(userId).menuTree();
  }

  public void invalidate() {
    version.incrementAndGet();
    cache.clear();
  }

  /** 全局固定窗口限流：同一 key 在 60 秒内最多 limit 次。 */
  public boolean allow(String key, int limit) {
    long now = System.currentTimeMillis();
    Deque<Long> times = rateBuckets.computeIfAbsent(key, k -> new ArrayDeque<>());
    synchronized (times) {
      while (!times.isEmpty() && now - times.peekFirst() > 60_000L) {
        times.pollFirst();
      }
      if (times.size() >= limit) {
        return false;
      }
      times.addLast(now);
      return true;
    }
  }

  public static List<MenuTreeNode> menuTreeOf(List<SysMenu> menus) {
    Map<Long, List<SysMenu>> byParent = new LinkedHashMap<>();
    for (SysMenu menu : menus) {
      byParent.computeIfAbsent(menu.parentId(), k -> new ArrayList<>()).add(menu);
    }
    return build(byParent, 0L);
  }

  private static List<MenuTreeNode> build(Map<Long, List<SysMenu>> byParent, long parentId) {
    List<SysMenu> children = byParent.get(parentId);
    if (children == null || children.isEmpty()) {
      return List.of();
    }
    List<MenuTreeNode> nodes = new ArrayList<>();
    for (SysMenu menu : children) {
      nodes.add(new MenuTreeNode(
          menu.id(), menu.parentId(), menu.menuName(), menu.menuType(), menu.routePath(),
          menu.icon(), menu.permCode(), menu.sortOrder(), menu.status(),
          build(byParent, menu.id())));
    }
    return nodes;
  }

  private Snapshot snapshot(long userId) {
    long now = System.currentTimeMillis();
    long currentVersion = version.get();
    Entry entry = cache.get(userId);
    if (entry != null && entry.version == currentVersion && entry.expiresAt > now) {
      return entry.value;
    }
    List<String> codes = List.copyOf(repo.permCodesOfUser(userId));
    List<MenuTreeNode> tree = menuTreeOf(repo.navMenusOfUser(userId));
    Snapshot snapshot = new Snapshot(codes, tree);
    cache.put(userId, new Entry(currentVersion, now + cacheTtlSeconds * 1000, snapshot));
    return snapshot;
  }
}
