package io.github.opendonationassistant.kick.reward.repository;

import io.github.opendonationassistant.commons.logging.ODALogger;
import io.github.opendonationassistant.kick.subscription.SubscribersDataRepository;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

public class KickRewardAccessRule {

  public static final String ROLE_BROADCASTER = "broadcaster";
  public static final String ROLE_SUBSCRIBER = "subscriber";

  private static final Set<String> KNOWN_ROLES = Set.of(
    ROLE_BROADCASTER,
    ROLE_SUBSCRIBER
  );

  private final ODALogger log = new ODALogger(this);
  private final KickRewardAccessRuleData data;
  private final SubscribersDataRepository subscribers;

  public KickRewardAccessRule(
    KickRewardAccessRuleData data,
    SubscribersDataRepository subscribers
  ) {
    this.data = data;
    this.subscribers = subscribers;
  }

  public KickRewardAccessRule(
    String mode,
    List<String> roles,
    List<String> users,
    List<String> excludedUsers,
    SubscribersDataRepository subscribers
  ) {
    this(
      new KickRewardAccessRuleData(mode, roles, users, excludedUsers),
      subscribers
    );
  }

  public KickRewardAccessRuleData data() {
    return data;
  }

  public String mode() {
    return data.mode();
  }

  public List<String> roles() {
    return data.roles();
  }

  public List<String> users() {
    return data.users();
  }

  public List<String> excludedUsers() {
    return data.excludedUsers();
  }

  @Nullable Denial denial(
    String recipientId,
    Redeemer redeemer,
    String broadcasterKickId
  ) {
    return switch (data.resolvedMode()) {
      case KickRewardAccessRuleData.MODE_ALL -> null;
      case KickRewardAccessRuleData.MODE_SELECTED -> selectedDenial(
        recipientId,
        redeemer,
        broadcasterKickId
      );
      default -> null;
    };
  }

  boolean allows(
    String recipientId,
    Redeemer redeemer,
    String broadcasterKickId
  ) {
    return denial(recipientId, redeemer, broadcasterKickId) == null;
  }

  public @Nullable Denial evaluate(
    String recipientId,
    Redeemer redeemer,
    String broadcasterKickId
  ) {
    return denial(recipientId, redeemer, broadcasterKickId);
  }

  private @Nullable Denial selectedDenial(
    String recipientId,
    Redeemer redeemer,
    String broadcasterKickId
  ) {
    if (containsNickname(data.excludedUsers(), redeemer.username())) {
      return Denial.EXCLUDED;
    }
    var roles = roles(data.roles());
    if (
      roles.contains(ROLE_BROADCASTER) &&
      isBroadcaster(redeemer, broadcasterKickId)
    ) {
      return null;
    }
    if (
      roles.contains(ROLE_SUBSCRIBER) && isSubscriber(recipientId, redeemer)
    ) {
      return null;
    }
    if (containsNickname(data.users(), redeemer.username())) {
      return null;
    }
    return Denial.ALLOW_RULE;
  }

  private boolean isBroadcaster(
    Redeemer redeemer,
    String broadcasterKickId
  ) {
    var viewerId = redeemer.kickUserId();
    return (
      !broadcasterKickId.isBlank() &&
      !viewerId.isBlank() &&
      viewerId.equals(broadcasterKickId)
    );
  }

  private boolean isSubscriber(String recipientId, Redeemer redeemer) {
    var viewerId = redeemer.kickUserId();
    if (viewerId.isBlank()) {
      return false;
    }
    try {
      return subscribers
        .findByRecipientIdAndKickUserId(recipientId, viewerId)
        .map(it -> it.activeAt(Instant.now()))
        .orElse(false);
    } catch (RuntimeException e) {
      log.error(
        "Failed to read the kick subscriber cache",
        Map.of(
          "recipientId",
          recipientId,
          "kickUserId",
          viewerId,
          "error",
          Objects.toString(e.getMessage(), "unknown error")
        )
      );
      return false;
    }
  }

  private static boolean containsNickname(
    List<String> nicknames,
    String username
  ) {
    var viewer = normalize(username);
    if (viewer.isEmpty()) {
      return false;
    }
    return nicknames(nicknames).contains(viewer);
  }

  private static Set<String> nicknames(List<String> nicknames) {
    var normalized = new LinkedHashSet<String>();
    for (var nickname : nicknames) {
      var entry = normalizeNickname(nickname);
      if (!entry.isEmpty()) {
        normalized.add(entry);
      }
    }
    return normalized;
  }

  private static List<String> roles(List<String> roles) {
    return roles
      .stream()
      .map(KickRewardAccessRule::normalize)
      .filter(KNOWN_ROLES::contains)
      .distinct()
      .toList();
  }

  private static String normalizeNickname(String nickname) {
    var normalized = normalize(nickname);
    return normalized.startsWith("@") ? normalized.substring(1) : normalized;
  }

  private static String normalize(String value) {
    return value.trim().toLowerCase(Locale.ROOT);
  }

  public record Redeemer(String kickUserId, String username) {}

  public enum Denial {
    EXCLUDED("excluded"),
    ALLOW_RULE("allow-rule");

    private final String label;

    Denial(String label) {
      this.label = label;
    }

    public String label() {
      return label;
    }
  }
}
