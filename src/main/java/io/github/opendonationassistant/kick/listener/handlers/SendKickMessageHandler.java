package io.github.opendonationassistant.kick.listener.handlers;

import io.github.opendonationassistant.commons.logging.ODALogger;
import io.github.opendonationassistant.events.AbstractMessageHandler;
import io.github.opendonationassistant.kick.account.KickAccount;
import io.github.opendonationassistant.kick.account.KickAccountRepository;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.serde.annotation.Serdeable;
import io.micronaut.validation.Validated;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import java.util.Objects;

@Singleton
@Validated
public class SendKickMessageHandler
  extends AbstractMessageHandler<
    SendKickMessageHandler.SendKickMessageCommand
  > {

  private final ODALogger log = new ODALogger(this);
  private final KickAccountRepository accounts;

  @Inject
  public SendKickMessageHandler(
    ObjectMapper mapper,
    KickAccountRepository accounts
  ) {
    super(mapper);
    this.accounts = accounts;
  }

  @Override
  public void handle(@Valid SendKickMessageCommand message) {
    try {
      accounts
        .findByRecipientIdAndRefreshTokenId(
          message.recipientId(),
          message.senderRefreshTokenId()
        )
        .join()
        .ifPresentOrElse(
          account -> send(message, account),
          () ->
            log.warn(
              "Kick account not found",
              Map.of(
                "recipientId",
                message.recipientId(),
                "senderRefreshTokenId",
                message.senderRefreshTokenId()
              )
            )
        );
    } catch (RuntimeException e) {
      log.error(
        "Failed to execute SendKickMessageCommand",
        Map.of(
          "recipientId",
          Objects.toString(message.recipientId(), ""),
          "recipientKickId",
          Objects.toString(message.recipientKickId(), ""),
          "message",
          Objects.toString(message.message(), ""),
          "error",
          Objects.toString(e.getMessage(), "")
        )
      );
      throw e;
    }
  }

  private void send(SendKickMessageCommand message, KickAccount account) {
    final var accountKickId = account.data().kickId();
    if (!accountKickId.equals(message.recipientKickId())) {
      log.error(
        "Kick channel does not belong to the recipient, refusing to send",
        Map.of(
          "recipientId",
          message.recipientId(),
          "accountKickId",
          accountKickId,
          "recipientKickId",
          message.recipientKickId()
        )
      );
      return;
    }

    final var data = account.chat().sendMessage(message.message()).join().data();
    if (data == null || !Boolean.TRUE.equals(data.isSent())) {
      log.warn(
        "Kick message was not sent",
        Map.of(
          "recipientId",
          Objects.toString(message.recipientId(), ""),
          "recipientKickId",
          Objects.toString(message.recipientKickId(), "")
        )
      );
      return;
    }

    final var messageId = data.messageId();
    if (messageId != null) {
      log.info(
        "Kick message sent",
        Map.of(
          "recipientId",
          message.recipientId(),
          "recipientKickId",
          message.recipientKickId(),
          "messageId",
          messageId
        )
      );
    }
  }

  @Serdeable
  public static record SendKickMessageCommand(
    @NotBlank String recipientId,
    @NotBlank String senderRefreshTokenId,
    @NotBlank String recipientKickId,
    @NotBlank String message
  ) {}

  @Override
  public Class<SendKickMessageCommand> payloadClass() {
    return SendKickMessageCommand.class;
  }
}
