package io.github.opendonationassistant.kick.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.opendonationassistant.integration.KickWebClient;
import io.github.opendonationassistant.kick.account.KickAccount;
import io.github.opendonationassistant.kick.account.KickAccountData;
import io.github.opendonationassistant.kick.account.KickAccountRepository;
import io.micronaut.http.HttpStatus;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;
import org.zalando.problem.Problem;
import org.zalando.problem.Status;
import org.zalando.problem.ThrowableProblem;

public class GetChannelInfoTest {

  private final KickAccountRepository accounts = mock(
    KickAccountRepository.class
  );
  private final KickWebClient kickWebClient = mock(KickWebClient.class);
  private final GetChannelInfo controller = new GetChannelInfo(
    accounts,
    kickWebClient
  );

  @Test
  public void rejectsMissingTokenId() {
    final var thrown = assertThrows(ThrowableProblem.class, () ->
      controller.getChannelInfo(new GetChannelInfo.GetChannelInfoCommand(null))
    );

    assertEquals(Status.BAD_REQUEST, thrown.getStatus());
    assertEquals("tokenId is required", thrown.getDetail());
    verifyNoInteractions(accounts, kickWebClient);
  }

  @Test
  public void rejectsBlankTokenId() {
    final var thrown = assertThrows(ThrowableProblem.class, () ->
      controller.getChannelInfo(new GetChannelInfo.GetChannelInfoCommand(" "))
    );

    assertEquals(Status.BAD_REQUEST, thrown.getStatus());
    verifyNoInteractions(accounts, kickWebClient);
  }

  @Test
  public void returnsChannelInfoForLinkedAccount() throws Exception {
    final var account = mock(KickAccount.class);
    when(account.data()).thenReturn(
      new KickAccountData("id", "kickId", "user", "recipient", "token")
    );
    when(accounts.findByRefreshTokenId("token")).thenReturn(
      CompletableFuture.completedFuture(Optional.of(account))
    );
    when(kickWebClient.getChannelInfo("user")).thenReturn(
      CompletableFuture.completedFuture(
        new GetChannelInfo.ChannelInfo(new GetChannelInfo.Chatroom("777"))
      )
    );

    final var response = controller
      .getChannelInfo(new GetChannelInfo.GetChannelInfoCommand("token"))
      .get();

    assertEquals(HttpStatus.OK, response.getStatus());
    assertEquals(
      "777",
      response.getBody(GetChannelInfo.ChannelInfo.class).orElseThrow().chatroom().id()
    );
  }

  @Test
  public void failsWithProblemWhenAccountIsMissing() {
    when(accounts.findByRefreshTokenId("missing")).thenReturn(
      CompletableFuture.completedFuture(Optional.empty())
    );

    final var thrown = assertThrows(ExecutionException.class, () ->
      controller
        .getChannelInfo(new GetChannelInfo.GetChannelInfoCommand("missing"))
        .get()
    );

    var problem = assertInstanceOf(Problem.class, thrown.getCause());
    assertEquals(Status.NOT_FOUND, problem.getStatus());
    assertEquals("account_not_found", problem.getParameters().get("code"));
  }
}
