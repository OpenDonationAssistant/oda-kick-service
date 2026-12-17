package io.github.opendonationassistant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.opendonationassistant.WidgetChangedEventListener.Widget;
import io.github.opendonationassistant.WidgetChangedEventListener.WidgetChangedEvent;
import io.github.opendonationassistant.WidgetChangedEventListener.WidgetConfig;
import io.github.opendonationassistant.WidgetChangedEventListener.WidgetProperty;
import io.github.opendonationassistant.kick.account.KickAccount;
import io.github.opendonationassistant.kick.account.KickAccountData;
import io.github.opendonationassistant.kick.account.KickAccountRepository;
import io.github.opendonationassistant.kick.reward.repository.KickRewardAccessRuleData;
import io.micronaut.serde.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class WidgetChangedEventListenerTest {

  private final KickAccountRepository accounts = mock(
    KickAccountRepository.class
  );
  private final KickAccount account = mock(KickAccount.class);
  private final WidgetChangedEventListener listener =
    new WidgetChangedEventListener(mock(ObjectMapper.class), accounts);

  @BeforeEach
  public void setUp() {
    when(accounts.findByRecipientId("rec")).thenReturn(
      CompletableFuture.completedFuture(Optional.of(account))
    );
    when(account.syncReward(any(), any(), any(), any(), any())).thenReturn(
      CompletableFuture.completedFuture(null)
    );
    when(account.updateRewardsAllowRule(any(), any())).thenReturn(
      CompletableFuture.completedFuture(null)
    );
    when(account.data()).thenReturn(
      new KickAccountData("id-1", "kick-1", "streamer", "rec", "rt-1")
    );
  }

  @Test
  public void persistsTheAccessRuleTogetherWithTheReward() throws IOException {
    var rule = new KickRewardAccessRuleData(
      KickRewardAccessRuleData.MODE_SELECTED,
      List.of("subscriber"),
      List.of("nick"),
      List.of("badnick")
    );

    listener.handle(
      event(
        mediaWidget(
          Map.of(
            "mode",
            "selected",
            "roles",
            List.of("subscriber"),
            "users",
            List.of("nick"),
            "excludedUsers",
            List.of("badnick")
          )
        )
      )
    );

    verify(account).syncReward("widget-1", "media", "Song", 100, rule);
    verify(account).updateRewardsAllowRule("widget-1", rule);
  }

  @Test
  public void rewritesTheRuleOfTheExistingWidgetRewards() throws IOException {
    listener.handle(event(mediaWidget(Map.of("mode", "all"))));

    verify(account).updateRewardsAllowRule(
      "widget-1",
      new KickRewardAccessRuleData("all", List.of(), List.of(), List.of())
    );
  }

  @Test
  public void treatsAMissingAccessRulePropertyAsAllowAll() throws IOException {
    listener.handle(event(mediaWidget(null)));

    verify(account).syncReward(
      "widget-1",
      "media",
      "Song",
      100,
      KickRewardAccessRuleData.allowingAll()
    );
    verify(account).updateRewardsAllowRule(
      "widget-1",
      KickRewardAccessRuleData.allowingAll()
    );
  }

  @Test
  public void ignoresWidgetsThatAreNotUpdated() throws IOException {
    var media = mediaWidget(Map.of("mode", "selected"));
    var created = new WidgetChangedEvent(
      "created",
      new Widget(
        "widget-1",
        "media",
        0,
        "Music",
        true,
        "rec",
        media
      ),
      "console",
      null
    );

    listener.handle(created);

    verifyNoInteractions(account);
  }

  @Test
  public void ignoresWidgetsWithoutThePointsToggle() {
    var disabled = new WidgetConfig(
      List.of(
        new WidgetProperty("kickPointsRequestsEnabled", null, "boolean", false),
        new WidgetProperty(
          "music-kick-request-allow",
          null,
          "composite",
          Map.of("mode", "selected")
        )
      )
    );

    assertDoesNotThrow(() ->
      listener.handle(
        new WidgetChangedEvent(
          "updated",
          new Widget("widget-1", "media", 0, "Music", true, "rec", disabled),
          "console",
          null
        )
      )
    );

    verify(account, never()).syncReward(any(), any(), any(), any(), any());
    verify(account, never()).updateRewardsAllowRule(any(), any());
  }

  @Test
  public void storesTheRuleEvenWhenTheRewardSyncFails() {
    var rule = new KickRewardAccessRuleData(
      KickRewardAccessRuleData.MODE_SELECTED,
      List.of(),
      List.of("allowed"),
      List.of("blocked")
    );
    when(account.syncReward(any(), any(), any(), any(), any())).thenReturn(
      CompletableFuture.failedFuture(new RuntimeException("invalid kick token"))
    );

    assertDoesNotThrow(() ->
      listener.handle(
        event(
          mediaWidget(
            Map.of(
              "mode",
              "selected",
              "roles",
              List.of(),
              "users",
              List.of("allowed"),
              "excludedUsers",
              List.of("blocked")
            )
          )
        )
      )
    );

    verify(account).updateRewardsAllowRule("widget-1", rule);
    verify(account).syncReward("widget-1", "media", "Song", 100, rule);
  }

  @Test
  public void storesTheRuleWhenTheRewardSyncThrows() {
    var rule = new KickRewardAccessRuleData(
      KickRewardAccessRuleData.MODE_SELECTED,
      List.of(),
      List.of("allowed"),
      List.of()
    );
    when(account.syncReward(any(), any(), any(), any(), any())).thenThrow(
      new IllegalStateException("kick is down")
    );

    assertDoesNotThrow(() ->
      listener.handle(
        event(
          mediaWidget(
            Map.of(
              "mode",
              "selected",
              "roles",
              List.of(),
              "users",
              List.of("allowed"),
              "excludedUsers",
              List.of()
            )
          )
        )
      )
    );

    verify(account).updateRewardsAllowRule("widget-1", rule);
  }

  @Test
  public void writesTheRuleBeforeThePlatformSync() throws IOException {
    listener.handle(event(mediaWidget(Map.of("mode", "all"))));

    var order = inOrder(account);
    order
      .verify(account)
      .updateRewardsAllowRule(eq("widget-1"), any());
    order
      .verify(account)
      .syncReward(
        eq("widget-1"),
        eq("media"),
        eq("Song"),
        eq(100),
        any()
      );
  }

  private static WidgetChangedEvent event(WidgetConfig config) {
    return new WidgetChangedEvent(
      "updated",
      new Widget("widget-1", "media", 0, "Music", true, "rec", config),
      "console",
      null
    );
  }

  private static WidgetConfig mediaWidget(@Nullable Object accessRule) {
    var properties = new ArrayList<WidgetProperty>();
    properties.add(
      new WidgetProperty("kickPointsRequestsEnabled", null, "boolean", true)
    );
    properties.add(
      new WidgetProperty("music-kick-request-title", null, "string", "Song")
    );
    properties.add(
      new WidgetProperty("music-kick-request-cost", null, "number", 100)
    );
    if (accessRule != null) {
      properties.add(
        new WidgetProperty(
          "music-kick-request-allow",
          null,
          "composite",
          accessRule
        )
      );
    }
    return new WidgetConfig(properties);
  }
}
