package io.github.opendonationassistant.kick.listener.handlers;

import com.fasterxml.uuid.Generators;
import io.github.opendonationassistant.events.AbstractMessageHandler;
import io.github.opendonationassistant.kick.account.KickAccountRepository;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.serde.annotation.Serdeable;
import io.micronaut.validation.Validated;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

@Singleton
@Validated
public class LinkAccountHandler
  extends AbstractMessageHandler<LinkAccountHandler.LinkKickAccount> {

  private final KickAccountRepository repository;

  @Inject
  public LinkAccountHandler(
    ObjectMapper mapper,
    KickAccountRepository repository
  ) {
    super(mapper);
    this.repository = repository;
  }

  @Serdeable
  public static record LinkKickAccount(
    @NotBlank String kickId,
    @NotBlank String username,
    @NotBlank String recipientId,
    @NotBlank String refreshTokenId
  ) {}

  @Override
  public void handle(@Valid LinkKickAccount message) throws IOException {
    repository
      .findByRecipientIdAndRefreshTokenId(
        message.recipientId(),
        message.refreshTokenId()
      )
      .thenCompose(existed -> {
        if (existed.isPresent()) {
          return CompletableFuture.completedFuture(null);
        }
        return repository.create(
          new io.github.opendonationassistant.kick.account.KickAccountData(
            Generators.timeBasedEpochGenerator().generate().toString(),
            message.kickId(),
            message.username(),
            message.recipientId(),
            message.refreshTokenId()
          )
        );
      })
      .join();
  }

  @Override
  public Class<LinkKickAccount> payloadClass() {
    return LinkKickAccount.class;
  }
}
