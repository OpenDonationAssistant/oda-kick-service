package io.github.opendonationassistant.kick.listener.handlers;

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

@Singleton
@Validated
public class UnlinkKickAccountHandler
  extends AbstractMessageHandler<
    UnlinkKickAccountHandler.UnlinkKickAccount
  > {

  private final KickAccountRepository repository;

  @Inject
  public UnlinkKickAccountHandler(
    ObjectMapper mapper,
    KickAccountRepository repository
  ) {
    super(mapper);
    this.repository = repository;
  }

  @Serdeable
  public static record UnlinkKickAccount(
    @NotBlank String recipientId,
    @NotBlank String refreshTokenId
  ) {}

  @Override
  public void handle(@Valid UnlinkKickAccount message) throws IOException {
    repository.delete(message.recipientId(), message.refreshTokenId()).join();
  }

  @Override
  public Class<UnlinkKickAccount> payloadClass() {
    return UnlinkKickAccount.class;
  }
}
