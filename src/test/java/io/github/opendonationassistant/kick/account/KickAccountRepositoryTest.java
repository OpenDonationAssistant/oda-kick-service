package io.github.opendonationassistant.kick.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.opendonationassistant.integration.KickClientFactory;
import io.github.opendonationassistant.integration.media.MediaRPC;
import io.github.opendonationassistant.kick.reward.repository.KickRewardDataRepository;
import io.github.opendonationassistant.kick.subscription.SubscribersDataRepository;
import io.github.opendonationassistant.rabbit.RabbitClient;
import java.util.Optional;
import org.junit.jupiter.api.Test;

public class KickAccountRepositoryTest {

  private final KickAccountDataRepository data = mock(
    KickAccountDataRepository.class
  );
  private final KickAccountRepository repository = new KickAccountRepository(
    data,
    mock(KickClientFactory.class),
    mock(KickRewardDataRepository.class),
    mock(MediaRPC.class),
    mock(SubscribersDataRepository.class),
    mock(RabbitClient.class)
  );

  @Test
  public void findsAccountByRefreshTokenId() throws Exception {
    final var entity = new KickAccountData(
      "id",
      "kickId",
      "user",
      "recipient",
      "token"
    );
    when(data.findOneByRefreshTokenId("token")).thenReturn(
      Optional.of(entity)
    );

    final var account = repository.findByRefreshTokenId("token").get();

    assertTrue(account.isPresent());
    assertEquals(entity, account.get().data());
    verify(data).findOneByRefreshTokenId("token");
  }

  @Test
  public void deletesAccountByRecipientIdAndRefreshTokenId() throws Exception {
    repository.delete("recipient", "token").get();

    verify(data).deleteByRecipientIdAndRefreshTokenId("recipient", "token");
  }
}
