package io.github.opendonationassistant.kick.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.opendonationassistant.integration.KickClient;
import io.github.opendonationassistant.integration.KickClientFactory;
import io.github.opendonationassistant.integration.KickDataClient.DataWrapper;
import io.github.opendonationassistant.integration.KickDataClient.SendChatMessageRequest;
import io.github.opendonationassistant.integration.KickDataClient.SendChatMessageResponse;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

public class KickChatTest {

  private final KickClient client = mock(KickClient.class);
  private final KickClientFactory factory = mock(KickClientFactory.class);

  @Test
  public void sendsToTheConfiguredChannel() {
    when(factory.create("rec", "rt-1")).thenReturn(
      CompletableFuture.completedFuture(client)
    );
    when(client.sendChatMessage(any())).thenReturn(
      CompletableFuture.completedFuture(
        new DataWrapper<>(new SendChatMessageResponse(true, "m-1"))
      )
    );

    var response = new KickChat(factory, "rec", "rt-1", "123")
      .sendMessage("hello")
      .join();

    assertEquals(Boolean.TRUE, Objects.requireNonNull(response.data()).isSent());
    var captor = ArgumentCaptor.forClass(SendChatMessageRequest.class);
    verify(client).sendChatMessage(captor.capture());
    assertEquals("hello", captor.getValue().content());
    assertEquals("user", captor.getValue().type());
    assertEquals("123", captor.getValue().broadcasterUserId());
  }

  @Test
  public void resolvesTheClientOnlyWhenSending() {
    var chat = new KickChat(factory, "rec", "rt-1", "123");

    verifyNoInteractions(factory);

    when(factory.create("rec", "rt-1")).thenReturn(
      CompletableFuture.completedFuture(client)
    );
    when(client.sendChatMessage(any())).thenReturn(
      CompletableFuture.completedFuture(
        new DataWrapper<>(new SendChatMessageResponse(true, "m-1"))
      )
    );

    chat.sendMessage("hello").join();

    verify(factory).create("rec", "rt-1");
  }

  @Test
  public void usesTheProvidedMessageType() {
    when(factory.create("rec", "rt-1")).thenReturn(
      CompletableFuture.completedFuture(client)
    );
    when(client.sendChatMessage(any())).thenReturn(
      CompletableFuture.completedFuture(
        new DataWrapper<>(new SendChatMessageResponse(true, "m-1"))
      )
    );

    new KickChat(factory, "rec", "rt-1", "123")
      .sendMessage("hello", "bot")
      .join();

    var captor = ArgumentCaptor.forClass(SendChatMessageRequest.class);
    verify(client).sendChatMessage(captor.capture());
    assertEquals("bot", captor.getValue().type());
  }

  @Test
  public void canWrapAnExistingClient() {
    when(client.sendChatMessage(any())).thenReturn(
      CompletableFuture.completedFuture(
        new DataWrapper<>(new SendChatMessageResponse(true, "m-1"))
      )
    );

    new KickChat(client, "123").sendMessage("hello").join();

    verify(client).sendChatMessage(any());
  }
}
