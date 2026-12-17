package io.github.opendonationassistant.kick.reward.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.opendonationassistant.kick.reward.repository.KickRewardAccessRule.Denial;
import io.github.opendonationassistant.kick.reward.repository.KickRewardAccessRule.Redeemer;
import io.github.opendonationassistant.kick.subscription.SubscribersData;
import io.github.opendonationassistant.kick.subscription.SubscribersDataRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class KickRewardAccessRuleTest {

  private static final String RECIPIENT_ID = "rec";
  private static final String BROADCASTER_ID = "boss";
  private static final String VIEWER_ID = "viewer-1";
  private static final String VIEWER_NICK = "viewer";

  private final SubscribersDataRepository subscribers = mock(
    SubscribersDataRepository.class
  );

  private KickRewardAccessRule guard;

  @BeforeEach
  public void setUp() {
    guard = new KickRewardAccessRule(
      KickRewardAccessRuleData.allowingAll(),
      subscribers
    );
  }

  @Test
  public void allowsInAllMode() {
    var rule = rule(
      "all",
      List.of("broadcaster"),
      List.of(),
      List.of("viewer")
    );

    assertNull(denial(rule, viewer(VIEWER_ID, VIEWER_NICK)));
    verifyNoInteractions(subscribers);
  }

  @Test
  public void allowsWhenTheModeIsUnknown() {
    var legacyRoleMode = rule(
      "role",
      List.of("subscriber"),
      List.of(),
      List.of()
    );
    var legacyUsersMode = rule(
      "users",
      List.of(),
      List.of("someone"),
      List.of()
    );
    var blankMode = rule("", List.of(), List.of(), List.of("viewer"));

    assertNull(denial(legacyRoleMode, viewer(VIEWER_ID, VIEWER_NICK)));
    assertNull(denial(legacyUsersMode, viewer(VIEWER_ID, VIEWER_NICK)));
    assertNull(denial(blankMode, viewer(VIEWER_ID, VIEWER_NICK)));
    verifyNoInteractions(subscribers);
  }

  @Test
  public void allowsTheBroadcaster() {
    var rule = rule("selected", List.of("broadcaster"), List.of(), List.of());

    assertNull(denial(rule, viewer(BROADCASTER_ID, VIEWER_NICK)));
    verifyNoInteractions(subscribers);
  }

  @Test
  public void allowsAnActiveSubscriber() {
    var rule = rule("selected", List.of("subscriber"), List.of(), List.of());
    givenSubscription(Instant.now().plusSeconds(3600));

    assertNull(denial(rule, viewer(VIEWER_ID, VIEWER_NICK)));
  }

  @Test
  public void deniesAnExpiredSubscriber() {
    var rule = rule("selected", List.of("subscriber"), List.of(), List.of());
    givenSubscription(Instant.now().minusSeconds(60));

    assertEquals(
      Denial.ALLOW_RULE,
      denial(rule, viewer(VIEWER_ID, VIEWER_NICK))
    );
  }

  @Test
  public void deniesWhenTheSubscriberCacheHasNoRow() {
    var rule = rule("selected", List.of("subscriber"), List.of(), List.of());
    when(
      subscribers.findByRecipientIdAndKickUserId(RECIPIENT_ID, VIEWER_ID)
    ).thenReturn(Optional.empty());

    assertEquals(
      Denial.ALLOW_RULE,
      denial(rule, viewer(VIEWER_ID, VIEWER_NICK))
    );
  }

  @Test
  public void deniesWhenTheSubscriberCacheCannotBeRead() {
    var rule = rule("selected", List.of("subscriber"), List.of(), List.of());
    when(
      subscribers.findByRecipientIdAndKickUserId(RECIPIENT_ID, VIEWER_ID)
    ).thenThrow(new RuntimeException("db is down"));

    assertEquals(
      Denial.ALLOW_RULE,
      denial(rule, viewer(VIEWER_ID, VIEWER_NICK))
    );
  }

  @Test
  public void allowsANicknameFromTheAllowList() {
    var rule = rule("selected", List.of(), List.of("Other", "viewer"), List.of());

    assertNull(denial(rule, viewer(VIEWER_ID, VIEWER_NICK)));
    verifyNoInteractions(subscribers);
  }

  @Test
  public void matchesTheAllowListCaseInsensitivelyAndWithoutTheAt() {
    var rule = rule(
      "selected",
      List.of(),
      List.of("@Viewer"),
      List.of()
    );

    assertNull(denial(rule, viewer(VIEWER_ID, " VIEWER ")));
  }

  @Test
  public void ignoresBlankAllowListEntries() {
    var rule = rule("selected", List.of(), List.of("", "  ", "@"), List.of());

    assertEquals(
      Denial.ALLOW_RULE,
      denial(rule, viewer(VIEWER_ID, VIEWER_NICK))
    );
  }

  @Test
  public void deniesABlacklistedSubscriberWithoutReadingTheCache() {
    var rule = rule(
      "selected",
      List.of("subscriber"),
      List.of(),
      List.of("Viewer")
    );

    assertEquals(
      Denial.EXCLUDED,
      denial(rule, viewer(VIEWER_ID, VIEWER_NICK))
    );
    verifyNoInteractions(subscribers);
  }

  @Test
  public void deniesABlacklistedNicknameThatIsAlsoAllowListed() {
    var rule = rule(
      "selected",
      List.of(),
      List.of("viewer"),
      List.of("@viewer")
    );

    assertEquals(
      Denial.EXCLUDED,
      denial(rule, viewer(VIEWER_ID, VIEWER_NICK))
    );
  }

  @Test
  public void deniesABlacklistedBroadcaster() {
    var rule = rule(
      "selected",
      List.of("broadcaster"),
      List.of(),
      List.of("viewer")
    );

    assertEquals(
      Denial.EXCLUDED,
      denial(rule, viewer(BROADCASTER_ID, VIEWER_NICK))
    );
  }

  @Test
  public void matchesTheBlacklistCaseInsensitivelyAndWithoutTheAt() {
    var rule = rule("selected", List.of(), List.of(), List.of("  @Viewer  "));

    assertEquals(
      Denial.EXCLUDED,
      denial(rule, viewer(VIEWER_ID, "VIEWER"))
    );
  }

  @Test
  public void deniesEveryoneWithoutRolesAndAllowList() {
    var rule = rule("selected", List.of(), List.of(), List.of());

    assertEquals(
      Denial.ALLOW_RULE,
      denial(rule, viewer(VIEWER_ID, VIEWER_NICK))
    );
    verifyNoInteractions(subscribers);
  }

  @Test
  public void ignoresUnknownRoles() {
    var rule = rule(
      "selected",
      List.of("moderator", "vip"),
      List.of(),
      List.of()
    );

    assertEquals(
      Denial.ALLOW_RULE,
      denial(rule, viewer(VIEWER_ID, VIEWER_NICK))
    );
    verifyNoInteractions(subscribers);
  }

  @Test
  public void deniesABlankNicknameInSelectedMode() {
    var rule = rule("selected", List.of(), List.of("viewer"), List.of());

    assertEquals(
      Denial.ALLOW_RULE,
      denial(rule, viewer(VIEWER_ID, ""))
    );
  }

  @Test
  public void doesNotTreatABlankBroadcasterIdAsAMatch() {
    var rule = rule("selected", List.of("broadcaster"), List.of(), List.of());
    var redeemer = new Redeemer("", VIEWER_NICK);

    assertEquals(
      Denial.ALLOW_RULE,
      new KickRewardAccessRule(rule, subscribers)
        .denial(RECIPIENT_ID, redeemer, "")
    );
  }

  @Test
  public void allowsIsTheInverseOfDenial() {
    var rule = rule("selected", List.of(), List.of("viewer"), List.of());

    assertNull(
      new KickRewardAccessRule(rule, subscribers)
        .denial(RECIPIENT_ID, viewer(VIEWER_ID, VIEWER_NICK), BROADCASTER_ID)
    );
    assertFalse(
      new KickRewardAccessRule(
        rule("selected", List.of(), List.of(), List.of("viewer")),
        subscribers
      ).allows(RECIPIENT_ID, viewer(VIEWER_ID, VIEWER_NICK), BROADCASTER_ID)
    );
  }

  @Test
  public void evaluateIsAnAliasForDenial() {
    var rule = rule("selected", List.of(), List.of(), List.of());

    assertEquals(
      Denial.ALLOW_RULE,
      new KickRewardAccessRule(rule, subscribers)
        .evaluate(RECIPIENT_ID, viewer(VIEWER_ID, VIEWER_NICK), BROADCASTER_ID)
    );
  }

  private @Nullable Denial denial(
    KickRewardAccessRuleData data,
    Redeemer redeemer
  ) {
    return new KickRewardAccessRule(data, subscribers)
      .denial(RECIPIENT_ID, redeemer, BROADCASTER_ID);
  }

  private static Redeemer viewer(String kickUserId, String username) {
    return new Redeemer(kickUserId, username);
  }

  private static KickRewardAccessRuleData rule(
    String mode,
    List<String> roles,
    List<String> users,
    List<String> excludedUsers
  ) {
    return new KickRewardAccessRuleData(mode, roles, users, excludedUsers);
  }

  private void givenSubscription(Instant expiresAt) {
    when(
      subscribers.findByRecipientIdAndKickUserId(RECIPIENT_ID, VIEWER_ID)
    ).thenReturn(
      Optional.of(
        new SubscribersData(
          SubscribersData.idOf(RECIPIENT_ID, VIEWER_ID),
          RECIPIENT_ID,
          VIEWER_ID,
          VIEWER_NICK,
          expiresAt,
          Instant.now()
        )
      )
    );
  }
}
