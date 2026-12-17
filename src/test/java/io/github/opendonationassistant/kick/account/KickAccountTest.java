package io.github.opendonationassistant.kick.account;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.opendonationassistant.integration.KickClient;
import io.github.opendonationassistant.integration.KickClientFactory;
import io.github.opendonationassistant.integration.KickDataClient;
import io.github.opendonationassistant.integration.KickDataClient.DataWrapper;
import io.github.opendonationassistant.integration.KickDataClient.SendChatMessageRequest;
import io.github.opendonationassistant.integration.KickDataClient.SendChatMessageResponse;
import io.github.opendonationassistant.integration.media.MediaRPC;
import io.github.opendonationassistant.kick.reward.repository.KickRewardAccessRuleData;
import io.github.opendonationassistant.kick.reward.repository.KickRewardData;
import io.github.opendonationassistant.kick.reward.repository.KickRewardDataRepository;
import io.github.opendonationassistant.kick.subscription.SubscribersDataRepository;
import io.github.opendonationassistant.rabbit.RabbitClient;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

public class KickAccountTest {

  private static final Instant CREATED_AT = Instant.parse(
    "2026-01-01T00:00:00Z"
  );
  private static final Instant EXPIRES_AT = Instant.parse(
    "2026-02-01T00:00:00Z"
  );

  private final KickClient kick = mock(KickClient.class);
  private final KickClientFactory kickFactory = mock(KickClientFactory.class);
  private final KickRewardDataRepository rewardRepository = mock(
    KickRewardDataRepository.class
  );
  private final MediaRPC media = mock(MediaRPC.class);
  private final SubscribersDataRepository subscribers = mock(
    SubscribersDataRepository.class
  );
  private final RabbitClient eventsRabbit = mock(RabbitClient.class);

  @BeforeEach
  public void stubKickApi() {
    when(kickFactory.create(anyString(), anyString())).thenReturn(
      CompletableFuture.completedFuture(kick)
    );
    when(kick.sendChatMessage(any())).thenReturn(
      CompletableFuture.completedFuture(
        new DataWrapper<>(new SendChatMessageResponse(true, "msg-1"))
      )
    );
  }

  private KickAccount account() {
    return account("123");
  }

  private KickAccount account(String kickId) {
    return account(kickId, "rec");
  }

  private KickAccount account(String kickId, String recipientId) {
    return new KickAccount(
      rewardRepository,
      kickFactory,
      media,
      subscribers,
      eventsRabbit,
      new KickAccountData("id-1", kickId, "user", recipientId, "rt-1")
    );
  }

  @Test
  public void sendsMessageWithAccountCredentials() {
    var response = account().chat().sendMessage("hello").join();

    assertEquals(
      Boolean.TRUE,
      Objects.requireNonNull(response.data()).isSent()
    );
    verify(kick).sendChatMessage(
      new SendChatMessageRequest("hello", "user", "123")
    );
  }

  @Test
  public void obtainsTheClientForTheAccountCredentials() {
    account().chat().sendMessage("hello").join();

    verify(kickFactory).create("rec", "rt-1");
  }

  @Test
  public void sendsMessageToTheAccountsOwnChannel() {
    account("987654").chat().sendMessage("hello").join();

    verify(kick).sendChatMessage(
      new SendChatMessageRequest("hello", "user", "987654")
    );
  }

  @Test
  public void returnsWrapperWhenIsSentIsUnknown() {
    when(kick.sendChatMessage(any())).thenReturn(
      CompletableFuture.completedFuture(
        new DataWrapper<>(new SendChatMessageResponse(null, null))
      )
    );

    var response = account().chat().sendMessage("hello").join();

    assertNotNull(response);
    assertNotNull(response.data());
  }

  @Test
  public void sendsKickIdVerbatim() {
    account("kick-abc").chat().sendMessage("hello").join();

    verify(kick).sendChatMessage(
      new SendChatMessageRequest("hello", "user", "kick-abc")
    );
  }

  @Test
  public void obtainsTheClientForRewardOperations() {
    account().client().join();

    verify(kickFactory).create("rec", "rt-1");
  }

  @Test
  public void createsTheRewardWhenTheWidgetHasNone() {
    givenCreatedReward();
    var rule = new KickRewardAccessRuleData(
      KickRewardAccessRuleData.MODE_SELECTED,
      List.of("subscriber"),
      List.of(),
      List.of("badnick")
    );

    account().syncReward("widget-1", "media", "Song", 100, rule).join();

    var captor = ArgumentCaptor.forClass(KickRewardData.class);
    verify(rewardRepository).save(captor.capture());
    assertEquals(rule, captor.getValue().allowRule());
    assertEquals("reward-1", captor.getValue().id());
    assertEquals("widget-1", captor.getValue().widgetId());
    verify(kick, never()).updateReward(anyString(), any());
  }

  @Test
  public void updatesTheExistingRewardInsteadOfCreatingAnotherOne() {
    when(rewardRepository.findByWidgetId("widget-1")).thenReturn(
      List.of(existingReward("reward-1"))
    );
    givenUpdatedReward();

    account()
      .syncReward(
        "widget-1",
        "media",
        "New song",
        250,
        KickRewardAccessRuleData.allowingAll()
      )
      .join();

    verify(kick).updateReward(
      "reward-1",
      new KickDataClient.RewardUpdateRequest("New song", 250)
    );
    verify(kick, never()).createReward(any());
    verify(rewardRepository, never()).save(any());
    verify(rewardRepository, never()).deleteById(anyString());
  }

  @Test
  public void updatesEveryRewardRowOfTheWidget() {
    when(rewardRepository.findByWidgetId("widget-1")).thenReturn(
      List.of(existingReward("reward-1"), existingReward("reward-2"))
    );
    givenUpdatedReward();

    account()
      .syncReward(
        "widget-1",
        "media",
        "Song",
        100,
        KickRewardAccessRuleData.allowingAll()
      )
      .join();

    var request = new KickDataClient.RewardUpdateRequest("Song", 100);
    verify(kick).updateReward("reward-1", request);
    verify(kick).updateReward("reward-2", request);
    verify(kick, never()).createReward(any());
    verify(rewardRepository, never()).save(any());
  }

  @Test
  public void createsTheRewardWhenNoRowMatchesTheWidgetType() {
    when(rewardRepository.findByWidgetId("widget-1")).thenReturn(
      List.of(
        new KickRewardData(
          "reward-1",
          "id-1",
          "widget-1",
          "other",
          KickRewardAccessRuleData.allowingAll()
        )
      )
    );
    givenCreatedReward();

    account()
      .syncReward(
        "widget-1",
        "media",
        "Song",
        100,
        KickRewardAccessRuleData.allowingAll()
      )
      .join();

    verify(kick).createReward(any());
    verify(kick, never()).updateReward(anyString(), any());
  }

  @Test
  public void propagatesRewardUpdateFailures() {
    when(rewardRepository.findByWidgetId("widget-1")).thenReturn(
      List.of(existingReward("reward-1"))
    );
    when(kick.updateReward(anyString(), any())).thenReturn(
      CompletableFuture.failedFuture(new IllegalStateException("kick is down"))
    );

    var future = account()
      .syncReward(
        "widget-1",
        "media",
        "Song",
        100,
        KickRewardAccessRuleData.allowingAll()
      );

    assertThrows(CompletionException.class, future::join);
  }

  private void givenUpdatedReward() {
    when(kick.updateReward(anyString(), any())).thenReturn(
      CompletableFuture.completedFuture(null)
    );
  }

  private static KickRewardData existingReward(String id) {
    return new KickRewardData(
      id,
      "id-1",
      "widget-1",
      "media",
      KickRewardAccessRuleData.allowingAll()
    );
  }

  @Test
  public void rewritesTheAccessRuleOfEveryWidgetReward() {
    when(rewardRepository.findByWidgetId("widget-1")).thenReturn(
      List.of(
        new KickRewardData(
          "reward-1",
          "id-1",
          "widget-1",
          "media",
          KickRewardAccessRuleData.allowingAll()
        ),
        new KickRewardData(
          "reward-2",
          "id-1",
          "widget-1",
          "media",
          KickRewardAccessRuleData.allowingAll()
        )
      )
    );
    var rule = new KickRewardAccessRuleData(
      "all",
      List.of(),
      List.of(),
      List.of()
    );

    account().updateRewardsAllowRule("widget-1", rule).join();

    var captor = ArgumentCaptor.forClass(KickRewardData.class);
    verify(rewardRepository, times(2)).update(captor.capture());
    assertTrue(
      captor.getAllValues().stream().allMatch(it -> rule.equals(it.allowRule()))
    );
    assertEquals(
      List.of("reward-1", "reward-2"),
      captor.getAllValues().stream().map(KickRewardData::id).toList()
    );
  }

  private void givenCreatedReward() {
    when(kick.createReward(any())).thenReturn(
      CompletableFuture.completedFuture(
        new DataWrapper<>(new KickDataClient.Created("reward-1"))
      )
    );
  }

  @Test
  public void linksTheRewardToTheAccount() {
    givenRewardExists();

    var owner = account();
    var reward = owner.reward("reward-1").orElseThrow();

    assertEquals(
      new KickRewardData(
        "reward-1",
        "id-1",
        "widget-1",
        "media",
        KickRewardAccessRuleData.allowingAll()
      ),
      reward.data()
    );
    assertEquals(owner, reward.account());
    assertEquals("rec", reward.recipientId());
  }

  @Test
  public void returnsNoRewardForUnknownId() {
    assertTrue(account().reward("unknown").isEmpty());
  }

  @Test
  public void linksTheRewardsOfTheWidget() {
    when(rewardRepository.findByWidgetId("widget-1")).thenReturn(
      List.of(
        new KickRewardData(
          "reward-1",
          "id-1",
          "widget-1",
          "media",
          KickRewardAccessRuleData.allowingAll()
        )
      )
    );

    var rewards = account().getRewardsForWidget("widget-1").toList();

    assertEquals(1, rewards.size());
    assertEquals("reward-1", rewards.get(0).data().id());
    assertEquals("rec", rewards.get(0).recipientId());
  }

  private void givenRewardExists() {
    when(rewardRepository.findById("reward-1")).thenReturn(
      Optional.of(
        new KickRewardData(
          "reward-1",
          "id-1",
          "widget-1",
          "media",
          KickRewardAccessRuleData.allowingAll()
        )
      )
    );
  }

  @Test
  public void cachesTheSubscriberOfASubscription() throws Exception {
    account().handleSubscription(
      "subscriber-1",
      "Sub",
      1,
      CREATED_AT,
      EXPIRES_AT
    );

    verify(subscribers).upsert(
      eq("rec:subscriber-1"),
      eq("rec"),
      eq("subscriber-1"),
      eq("Sub"),
      eq(EXPIRES_AT),
      any()
    );
    verify(eventsRabbit).sendEvent(any());
  }

  @Test
  public void cachesEveryGiftedSubscriber() throws Exception {
    account().handleSubscriptionGift(
      "Gifter",
      2,
      CREATED_AT,
      List.of(
        new KickAccount.Subscriber("giftee-1", "First"),
        new KickAccount.Subscriber("giftee-2", "Second")
      ),
      EXPIRES_AT
    );

    verify(subscribers).upsert(
      eq("rec:giftee-1"),
      eq("rec"),
      eq("giftee-1"),
      eq("First"),
      eq(EXPIRES_AT),
      any()
    );
    verify(subscribers).upsert(
      eq("rec:giftee-2"),
      eq("rec"),
      eq("giftee-2"),
      eq("Second"),
      eq(EXPIRES_AT),
      any()
    );
    verify(eventsRabbit).sendEvent(any());
  }

  @Test
  public void aFailingSubscriberCacheDoesNotFailTheAccount() throws Exception {
    doThrow(new RuntimeException("db is down"))
      .when(subscribers)
      .upsert(any(), any(), any(), any(), any(), any());

    assertDoesNotThrow(() ->
      account().handleSubscription(
        "subscriber-1",
        "Sub",
        1,
        CREATED_AT,
        EXPIRES_AT
      )
    );

    verify(eventsRabbit).sendEvent(any());
  }
}
