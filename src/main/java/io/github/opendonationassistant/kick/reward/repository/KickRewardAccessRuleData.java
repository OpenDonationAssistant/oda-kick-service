package io.github.opendonationassistant.kick.reward.repository;

import io.micronaut.serde.annotation.Serdeable;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

@Serdeable
public record KickRewardAccessRuleData(
  String mode,
  List<String> roles,
  List<String> users,
  List<String> excludedUsers
) {
  public static final String MODE_ALL = "all";
  public static final String MODE_SELECTED = "selected";

  public KickRewardAccessRuleData {
    mode = mode == null || mode.isBlank() ? MODE_ALL : mode;
    roles = roles == null ? List.of() : List.copyOf(roles);
    users = users == null ? List.of() : List.copyOf(users);
    excludedUsers = excludedUsers == null
      ? List.of()
      : List.copyOf(excludedUsers);
  }

  public static KickRewardAccessRuleData allowingAll() {
    return new KickRewardAccessRuleData(
      MODE_ALL,
      List.of(),
      List.of(),
      List.of()
    );
  }

  public static KickRewardAccessRuleData from(@Nullable Object value) {
    if (!(value instanceof Map<?, ?> properties)) {
      return allowingAll();
    }
    return new KickRewardAccessRuleData(
      text(properties.get("mode")),
      strings(properties.get("roles")),
      strings(properties.get("users")),
      strings(properties.get("excludedUsers"))
    );
  }

  public String resolvedMode() {
    var normalized = mode.trim().toLowerCase(Locale.ROOT);
    return MODE_SELECTED.equals(normalized) ? MODE_SELECTED : MODE_ALL;
  }

  public String resolveMode() {
    return resolvedMode();
  }

  private static String text(@Nullable Object value) {
    return value == null ? MODE_ALL : value.toString();
  }

  private static List<String> strings(@Nullable Object value) {
    if (!(value instanceof List<?> entries)) {
      return List.of();
    }
    return entries
      .stream()
      .filter(String.class::isInstance)
      .map(String.class::cast)
      .toList();
  }
}
