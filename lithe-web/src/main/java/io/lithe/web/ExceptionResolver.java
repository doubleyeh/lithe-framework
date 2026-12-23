package io.lithe.web;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;

final class ExceptionResolver {

  record Registration(Class<? extends Throwable> type, ExceptionHandler handler, int order) {}

  private final List<Registration> registrations;

  ExceptionResolver(List<Registration> registrations) {
    this.registrations = List.copyOf(registrations);
  }

  ExceptionHandler resolve(Throwable exception) {
    ExceptionHandler best = null;
    int bestOrder = Integer.MAX_VALUE;
    int bestDistance = Integer.MAX_VALUE;
    for (Registration registration : registrations) {
      if (!registration.type().isInstance(exception)) {
        continue;
      }
      int distance = distance(exception.getClass(), registration.type());
      if (distance < bestDistance
          || (distance == bestDistance && registration.order() < bestOrder)) {
        bestDistance = distance;
        bestOrder = registration.order();
        best = registration.handler();
      }
    }
    return best;
  }

  private static int distance(Class<?> actual, Class<?> target) {
    Queue<Class<?>> queue = new ArrayDeque<>();
    Queue<Integer> distances = new ArrayDeque<>();
    Set<Class<?>> seen = new HashSet<>();
    queue.add(actual);
    distances.add(0);
    seen.add(actual);
    while (!queue.isEmpty()) {
      Class<?> current = queue.remove();
      int currentDistance = distances.remove();
      if (current == target) {
        return currentDistance;
      }
      List<Class<?>> parents = new ArrayList<>();
      if (current.getSuperclass() != null) {
        parents.add(current.getSuperclass());
      }
      for (Class<?> iface : current.getInterfaces()) {
        parents.add(iface);
      }
      for (Class<?> parent : parents) {
        if (seen.add(parent)) {
          queue.add(parent);
          distances.add(currentDistance + 1);
        }
      }
    }
    return Integer.MAX_VALUE;
  }

  static Registration registration(
      Class<? extends Throwable> type, ExceptionHandler handler, int order) {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(handler, "handler");
    return new Registration(type, handler, order);
  }
}
