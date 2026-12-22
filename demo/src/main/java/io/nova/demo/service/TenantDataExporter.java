package io.nova.demo.service;

import io.nova.aot.Component;
import io.nova.demo.common.BusinessException;
import io.nova.demo.common.ErrorCode;
import io.nova.demo.data.SqlRepo;
import io.nova.demo.support.CsvExporter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 租户数据导出：每张表一个 CSV，打包成 ZIP；凭据列只留 ***。 */
@Component
public class TenantDataExporter {

  private static final List<String> JUNCTION_TABLES =
      List.of("sys_user_role", "sys_role_menu", "sys_role_dept");
  private static final Set<String> CREDENTIAL_COLUMNS = Set.of("password", "password_history");

  private final SqlRepo repo;

  public TenantDataExporter(SqlRepo repo) {
    this.repo = repo;
  }

  public byte[] export(long tenantId) {
    List<String> tables = new ArrayList<>(JUNCTION_TABLES);
    tables.addAll(repo.tenantScopedTables());
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    List<String> manifest = new ArrayList<>();
    try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
      for (String table : tables) {
        List<String> columns = repo.tableColumns(table);
        List<Map<String, String>> rows = repo.selectTenantRows(table, columns, tenantId);
        List<List<String>> cells = new ArrayList<>();
        for (Map<String, String> row : rows) {
          List<String> line = new ArrayList<>();
          for (String column : columns) {
            line.add(CREDENTIAL_COLUMNS.contains(column) ? "***" : row.getOrDefault(column, ""));
          }
          cells.add(line);
        }
        zip.putNextEntry(new ZipEntry(table + ".csv"));
        zip.write(CsvExporter.toCsv(columns, cells));
        zip.closeEntry();
        manifest.add(table + "," + rows.size());
      }
      zip.putNextEntry(new ZipEntry("manifest.txt"));
      zip.write(("表,行数\n" + String.join("\n", manifest)
          + "\n注:密码哈希等凭据列不导出,值为 ***。\n").getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    } catch (IOException ex) {
      throw new BusinessException(ErrorCode.SYSTEM_ERROR, "导出失败");
    }
    return out.toByteArray();
  }
}
