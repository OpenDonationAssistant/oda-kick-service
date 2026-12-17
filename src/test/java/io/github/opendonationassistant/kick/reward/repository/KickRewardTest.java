package io.github.opendonationassistant.kick.reward.repository;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.opendonationassistant.integration.KickClient;
import io.github.opendonationassistant.integration.KickDataClient.DataWrapper;
import io.github.opendonationassistant.integration.KickDataClient.FailedRedemption;
import io.github.opendonationassistant.integration.KickDataClient.SendChatMessageResponse;
import io.github.opendonationassistant.integration.media.MediaRPC;
import io.github.opendonationassistant.kick.account.KickAccount;
import io.github.opendonationassistant.kick.account.KickAccountData;
import io.github.opendonationassistant.kick.chat.KickChat;
import io.github.opendonationassistant.kick.events.KickRewardEvent;
import io.github.opendonationassistant.kick.subscription.SubscribersDataRepository;
import io.github.opendonationassistant.kick.webhook.KickEventsWebhook.KickRewardPayload;
import io.github.opendonationassistant.kick.webhook.KickEventsWebhook.KickUser;
import io.github.opendonationassistant.kick.webhook.KickEventsWebhook.Reward;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.zalando.problem.Problem;

public class KickRewardTest {

  private static final KickRewardData DATA = new KickRewardData(
    "reward-1",
    "id-1",
    "widget-1",
    "media",
    KickRewardAccessRuleData.allowingAll()
  );
  private static final KickAccountData ACCOUNT_DATA = new KickAccountData(
    "id-1",
    "123",
    "user",
    "rec",
    "rt-1"
  );

  private MediaRPC media;
  private KickClient kick;
  private KickAccount account;
  private KickChat chat;
  private SubscribersDataRepository subscribers;
  private KickReward reward;

  @BeforeEach
  public void setUp() {
    media = mock(MediaRPC.class);
    kick = mock(KickClient.class);
    account = mock(KickAccount.class);
    chat = mock(KickChat.class);
    subscribers = mock(SubscribersDataRepository.class);
    when(account.data()).thenReturn(ACCOUNT_DATA);
    when(account.client()).thenReturn(
      CompletableFuture.completedFuture(kick)
    );
    when(account.chat()).thenReturn(chat);
    givenChatMessageSent();
    reward = new KickReward(DATA, account, media, subscribers);
  }

  @Test
  public void exposesItsDataAccountAndRecipient() {
    assertEquals(DATA, reward.data());
    assertEquals(account, reward.account());
    assertEquals("rec", reward.recipientId());
    assertNotNull(reward.accessRule());
  }

  @Test
  public void usesTheRedemptionIdAsMediaId() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse("redemption-1", "added")
      )
    );

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    verify(media).add(
      new MediaRPC.AddMediaRequest(
        "redemption-1",
        "water",
        "viewer",
        "rec",
        "kick"
      )
    );
    verifyNoInteractions(kick);
  }

  @Test
  public void resolvesTheAccountClientOnlyWhenAKickCallIsNeeded() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "unsupported url")
      )
    );
    givenRefundSucceeds();

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate").join();

    verify(account).client();
    verify(kick).rejectRedemption("redemption-1");
  }

  @Test
  public void doesNotFailWhenTheTokenCannotBeResolved() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "unsupported url")
      )
    );
    when(account.client()).thenReturn(
      CompletableFuture.failedFuture(
        Problem.builder().withTitle("Can't obtain access token").build()
      )
    );

    var result = reward.addMedia(
      "redemption-1",
      "water",
      "viewer",
      "Hydrate"
    );

    assertDoesNotThrow(() -> result.join());
    verify(kick, never()).rejectRedemption(any());
  }

  @Test
  public void usesTheSameMediaIdForRedeliveredRedemption() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse("redemption-1", "added")
      )
    );

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");
    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    var captor = ArgumentCaptor.forClass(MediaRPC.AddMediaRequest.class);
    verify(media, times(2)).add(captor.capture());
    assertEquals(
      captor.getAllValues().get(0).id(),
      captor.getAllValues().get(1).id()
    );
  }

  @Test
  public void usesDifferentMediaIdsForDifferentRedemptions() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse("redemption-1", "added")
      )
    );

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");
    reward.addMedia("redemption-2", "water", "viewer", "Hydrate");

    var captor = ArgumentCaptor.forClass(MediaRPC.AddMediaRequest.class);
    verify(media, times(2)).add(captor.capture());
    assertNotEquals(
      captor.getAllValues().get(0).id(),
      captor.getAllValues().get(1).id()
    );
  }

  @Test
  public void refundsAndNotifiesChatWhenMediaWasRejected() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "unsupported url")
      )
    );
    givenRefundSucceeds();

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    var message = capturedChatMessage();
    assertTrue(message.contains("@viewer"));
    assertTrue(message.contains("Hydrate"));
    assertTrue(message.contains("unsupported url"));
    assertTrue(message.contains("Баллы за награду возвращены"));
    verify(kick).rejectRedemption("redemption-1");
  }

  @Test
  public void sendsTheFailureMessageThroughTheAccountsChat() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "unsupported url")
      )
    );
    givenRefundSucceeds();

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    verify(account).chat();
    verify(chat).sendMessage(anyString());
  }

  @Test
  public void hidesInternalFailuresFromTheViewer() {
    when(media.add(any())).thenThrow(new RuntimeException("rpc timeout"));
    givenRefundSucceeds();

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    var message = capturedChatMessage();
    assertTrue(message.contains("@viewer"));
    assertTrue(message.contains("Hydrate"));
    assertFalse(message.contains("rpc timeout"));
    assertTrue(message.contains("Баллы за награду возвращены"));
    verify(kick).rejectRedemption("redemption-1");
  }

  @Test
  public void tellsTheViewerWhenTheRedemptionWasAlreadyResolved() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "unsupported url")
      )
    );
    givenRefund(
      new DataWrapper<>(
        List.of(new FailedRedemption("redemption-1", "NOT_PENDING"))
      )
    );

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    var message = capturedChatMessage();
    assertTrue(message.contains("уже была обработана"));
    assertFalse(message.contains("вернуть автоматически не удалось"));
  }

  @Test
  public void reportsWhenThePointsCouldNotBeReturned() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "unsupported url")
      )
    );
    givenRefund(
      new DataWrapper<>(
        List.of(new FailedRedemption("redemption-1", "UNKNOWN"))
      )
    );

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    assertTrue(
      capturedChatMessage()
        .contains("Баллы вернуть автоматически не удалось")
    );
  }

  @Test
  public void treatsARejectResponseWithoutDataAsFailure() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "unsupported url")
      )
    );
    givenRefund(new DataWrapper<>(null));

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    assertTrue(
      capturedChatMessage()
        .contains("Баллы вернуть автоматически не удалось")
    );
  }

  @Test
  public void doesNotFailWhenTheRefundFutureFails() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "unsupported url")
      )
    );
    when(kick.rejectRedemption(any())).thenReturn(
      CompletableFuture.failedFuture(new RuntimeException("kick timeout"))
    );

    assertDoesNotThrow(() ->
      reward.addMedia("redemption-1", "water", "viewer", "Hydrate")
    );

    assertTrue(
      capturedChatMessage()
        .contains("Баллы вернуть автоматически не удалось")
    );
  }

  @Test
  public void doesNotFailWhenTheRefundThrows() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "unsupported url")
      )
    );
    when(kick.rejectRedemption(any())).thenThrow(
      new RuntimeException("kick api is down")
    );

    assertDoesNotThrow(() ->
      reward.addMedia("redemption-1", "water", "viewer", "Hydrate")
    );

    assertTrue(
      capturedChatMessage()
        .contains("Баллы вернуть автоматически не удалось")
    );
  }

  @Test
  public void doesNotFailWhenTheChatMessageFails() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "unsupported url")
      )
    );
    givenRefundSucceeds();
    when(chat.sendMessage(anyString())).thenReturn(
      CompletableFuture.failedFuture(new RuntimeException("chat is down"))
    );

    assertDoesNotThrow(() ->
      reward.addMedia("redemption-1", "water", "viewer", "Hydrate")
    );

    verify(kick).rejectRedemption("redemption-1");
  }

  @Test
  public void skipsTheMediaRequestWithoutARedemptionId() {
    reward.addMedia(null, "water", "viewer", "Hydrate");

    verifyNoInteractions(media);
    verify(kick, never()).rejectRedemption(any());
    var message = capturedChatMessage();
    assertTrue(message.contains("@viewer"));
    assertTrue(message.contains("Hydrate"));
    assertTrue(message.contains("Баллы вернуть автоматически не удалось"));
  }

  @Test
  public void skipsTheMediaRequestForABlankRedemptionId() {
    reward.addMedia("   ", "water", "viewer", "Hydrate");

    verifyNoInteractions(media);
    verify(kick, never()).rejectRedemption(any());
    assertTrue(capturedChatMessage().contains("@viewer"));
  }

  @Test
  public void treatsANullResponseAsARejectedMedia() {
    when(media.add(any())).thenReturn(CompletableFuture.completedFuture(null));
    givenRefundSucceeds();

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    assertTrue(
      capturedChatMessage().contains("Баллы за награду возвращены")
    );
    verify(kick).rejectRedemption("redemption-1");
  }

  @Test
  public void omitsABlankFailureReason() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "  ")
      )
    );
    givenRefundSucceeds();

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    var message = capturedChatMessage();
    assertTrue(message.contains("»."));
    assertFalse(message.contains("»:"));
  }

  @Test
  public void truncatesALongFailureReason() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse(null, "ошибка ".repeat(100))
      )
    );
    givenRefundSucceeds();

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    var message = capturedChatMessage();
    assertTrue(
      message.contains("ошибка ".repeat(100).substring(0, 150) + "…")
    );
  }

  @Test
  public void completesOnlyWhenTheMediaReplyArrives() {
    var reply = new CompletableFuture<MediaRPC.AddMediaResponse>();
    when(media.add(any())).thenReturn(reply);

    var result = reward.addMedia(
      "redemption-1",
      "water",
      "viewer",
      "Hydrate"
    );

    assertFalse(result.isDone());
    reply.complete(new MediaRPC.AddMediaResponse("redemption-1", "added"));
    assertTrue(result.isDone());
    verifyNoInteractions(kick);
  }

  @Test
  public void refundsWhenTheMediaFutureFails() {
    when(media.add(any())).thenReturn(
      CompletableFuture.failedFuture(new RuntimeException("rpc timeout"))
    );
    givenRefundSucceeds();

    reward.addMedia("redemption-1", "water", "viewer", "Hydrate");

    var message = capturedChatMessage();
    assertFalse(message.contains("rpc timeout"));
    assertTrue(message.contains("Баллы за награду возвращены"));
    verify(kick).rejectRedemption("redemption-1");
  }

  @Test
  public void deniesWithTheFixedReasonAndRefunds() {
    givenRefundSucceeds();

    var denial = reward.denyAccess("redemption-1", "viewer");

    assertEquals(
      "@viewer, награда недоступна: этот заказ доступен не всем зрителям. Баллы возвращены.",
      capturedChatMessage()
    );
    assertDoesNotThrow(denial::join);
    verify(kick).rejectRedemption("redemption-1");
    verifyNoInteractions(media);
  }

  @Test
  public void refundsBeforeNotifyingTheViewer() {
    givenRefundSucceeds();

    var denial = reward.denyAccess("redemption-1", "viewer");

    var order = inOrder(kick, chat);
    order.verify(kick).rejectRedemption("redemption-1");
    order.verify(chat).sendMessage(anyString());
    assertDoesNotThrow(denial::join);
  }

  @Test
  public void completesTheDenialOnlyAfterTheRefundAndTheNotice() {
    var refund = new CompletableFuture<DataWrapper<List<FailedRedemption>>>();
    var chatMessage = new CompletableFuture<
      DataWrapper<SendChatMessageResponse>
    >();
    when(kick.rejectRedemption("redemption-1")).thenReturn(refund);
    when(chat.sendMessage(anyString())).thenReturn(chatMessage);

    var denial = reward.denyAccess("redemption-1", "viewer");

    assertFalse(denial.isDone());
    verify(kick).rejectRedemption("redemption-1");
    refund.complete(new DataWrapper<>(List.<FailedRedemption>of()));
    verify(chat).sendMessage(anyString());
    assertFalse(denial.isDone());
    chatMessage.complete(
      new DataWrapper<>(new SendChatMessageResponse(true, "m-1"))
    );
    assertTrue(denial.isDone());
  }

  @Test
  public void completesTheDenialWhenTheRefundFails() {
    when(kick.rejectRedemption(any())).thenReturn(
      CompletableFuture.failedFuture(new RuntimeException("kick timeout"))
    );

    var denial = reward.denyAccess("redemption-1", "viewer");

    assertDoesNotThrow(denial::join);
    assertTrue(
      capturedChatMessage()
        .contains("Баллы вернуть автоматически не удалось")
    );
  }

  @Test
  public void tellsTheViewerWhenTheDeniedRedemptionWasAlreadyResolved() {
    givenRefund(
      new DataWrapper<>(
        List.of(new FailedRedemption("redemption-1", "NOT_PENDING"))
      )
    );

    var denial = reward.denyAccess("redemption-1", "viewer");

    var message = capturedChatMessage();
    assertTrue(message.contains("награда недоступна"));
    assertTrue(message.contains("уже была обработана"));
    assertFalse(message.contains("Баллы возвращены"));
    assertDoesNotThrow(denial::join);
  }

  @Test
  public void doesNotFailWhenTheDenialNoticeCannotBeSent() {
    when(kick.rejectRedemption(any())).thenReturn(
      CompletableFuture.completedFuture(
        new DataWrapper<>(List.<FailedRedemption>of())
      )
    );
    when(chat.sendMessage(anyString())).thenReturn(
      CompletableFuture.failedFuture(new RuntimeException("chat is down"))
    );

    var denial = reward.denyAccess("redemption-1", "viewer");

    assertDoesNotThrow(denial::join);
    verify(kick).rejectRedemption("redemption-1");
  }

  @Test
  public void executesAPendingRedemptionAndPublishesTheEvent() {
    when(media.add(any())).thenReturn(
      CompletableFuture.completedFuture(
        new MediaRPC.AddMediaResponse("redemption-1", "added")
      )
    );

    reward.execute(pendingPayload("redemption-1")).join();

    verify(media).add(
      new MediaRPC.AddMediaRequest(
        "redemption-1",
        "song",
        "donor",
        "rec",
        "kick"
      )
    );
    var event = capturedRewardEvent();
    assertEquals("pending", event.status());
    assertEquals("reward-1", event.rewardId());
    assertEquals("rec", event.recipientId());
    assertEquals("donor", event.username());
  }

  @Test
  public void executesOnlyPendingRedemptions() {
    reward.execute(payload("accepted", "song", "redemption-1")).join();

    verifyNoInteractions(media);
    assertEquals("accepted", capturedRewardEvent().status());
  }

  @Test
  public void skipsTheEventWhenTheAccessRuleDenies() {
    var denied = new KickReward(
      new KickRewardData(
        "reward-1",
        "id-1",
        "widget-1",
        "media",
        new KickRewardAccessRuleData(
          KickRewardAccessRuleData.MODE_SELECTED,
          List.of(),
          List.of(),
          List.of("donor")
        )
      ),
      account,
      media,
      subscribers
    );
    givenRefundSucceeds();

    denied.execute(pendingPayload("redemption-1")).join();

    verify(media, never()).add(any());
    verify(account, never()).sendEvent(any(), any());
    verify(kick).rejectRedemption("redemption-1");
    assertTrue(capturedChatMessage().contains("награда недоступна"));
  }

  @Test
  public void keepsTheEventIdStableForTheSameRedemption() {
    reward.execute(payload("accepted", "song", "redemption-1")).join();
    reward.execute(payload("accepted", "song", "redemption-1")).join();

    var captor = ArgumentCaptor.forClass(KickRewardEvent.class);
    verify(account, times(2)).sendEvent(captor.capture(), eq("reward"));
    assertEquals(
      captor.getAllValues().get(0).id(),
      captor.getAllValues().get(1).id()
    );
  }

  @Test
  public void differentRedemptionsProduceDifferentEventIds() {
    reward.execute(payload("accepted", "song", "redemption-1")).join();
    reward.execute(payload("accepted", "song", "redemption-2")).join();

    var captor = ArgumentCaptor.forClass(KickRewardEvent.class);
    verify(account, times(2)).sendEvent(captor.capture(), eq("reward"));
    assertNotEquals(
      captor.getAllValues().get(0).id(),
      captor.getAllValues().get(1).id()
    );
  }

  private void givenChatMessageSent() {
    when(chat.sendMessage(anyString())).thenReturn(
      CompletableFuture.completedFuture(
        new DataWrapper<>(new SendChatMessageResponse(true, "m-1"))
      )
    );
  }

  private void givenRefundSucceeds() {
    givenRefund(new DataWrapper<>(List.<FailedRedemption>of()));
  }

  private void givenRefund(DataWrapper<List<FailedRedemption>> response) {
    when(kick.rejectRedemption(any())).thenReturn(
      CompletableFuture.completedFuture(response)
    );
  }

  private String capturedChatMessage() {
    var captor = ArgumentCaptor.forClass(String.class);
    verify(chat).sendMessage(captor.capture());
    return captor.getValue();
  }

  private KickRewardEvent capturedRewardEvent() {
    var captor = ArgumentCaptor.forClass(KickRewardEvent.class);
    verify(account).sendEvent(captor.capture(), eq("reward"));
    return captor.getValue();
  }

  private static KickRewardPayload pendingPayload(String redemptionId) {
    return payload("pending", "song", redemptionId);
  }

  private static KickRewardPayload payload(
    String status,
    String input,
    String redemptionId
  ) {
    return new KickRewardPayload(
      redemptionId,
      input,
      status,
      new Reward("Song", "reward-1", 100),
      new KickUser("redeemer-1", "donor"),
      new KickUser("broadcaster-1", "streamer")
    );
  }
}
