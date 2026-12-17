package io.github.opendonationassistant.kick.chat;

import io.github.opendonationassistant.integration.KickClient;
import io.github.opendonationassistant.integration.KickClientFactory;
import io.github.opendonationassistant.integration.KickDataClient.DataWrapper;
import io.github.opendonationassistant.integration.KickDataClient.SendChatMessageRequest;
import io.github.opendonationassistant.integration.KickDataClient.SendChatMessageResponse;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public class KickChat {

  private static final String MESSAGE_TYPE = "user";

  private final Supplier<CompletableFuture<KickClient>> client;
  private final String channelId;

  public KickChat(
    KickClientFactory clientFactory,
    String recipientId,
    String refreshTokenId,
    String channelId
  ) {
    this(
      () -> clientFactory.create(recipientId, refreshTokenId),
      channelId
    );
  }

  public KickChat(KickClient client, String channelId) {
    this(() -> CompletableFuture.completedFuture(client), channelId);
  }

  private KickChat(
    Supplier<CompletableFuture<KickClient>> client,
    String channelId
  ) {
    this.client = client;
    this.channelId = channelId;
  }

  public CompletableFuture<DataWrapper<SendChatMessageResponse>> sendMessage(
    String content
  ) {
    return sendMessage(content, MESSAGE_TYPE);
  }

  public CompletableFuture<DataWrapper<SendChatMessageResponse>> sendMessage(
    String content,
    String type
  ) {
    return client
      .get()
      .thenCompose(kick ->
        kick.sendChatMessage(
          new SendChatMessageRequest(content, type, channelId)
        )
      );
  }

  public CompletableFuture<DataWrapper<SendChatMessageResponse>> send(
    String content
  ) {
    return sendMessage(content);
  }
}
