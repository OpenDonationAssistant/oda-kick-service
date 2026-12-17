package io.github.opendonationassistant.kick.reward.repository;

import io.github.opendonationassistant.commons.logging.ODALogger;
import io.github.opendonationassistant.integration.KickClient;
import io.github.opendonationassistant.integration.KickDataClient.DataWrapper;
import io.github.opendonationassistant.integration.KickDataClient.FailedRedemption;
import io.github.opendonationassistant.integration.KickDataClient.SendChatMessageResponse;
import io.github.opendonationassistant.integration.media.MediaRPC;
import io.github.opendonationassistant.kick.account.KickAccount;
import io.github.opendonationassistant.kick.events.KickRewardEvent;
import io.github.opendonationassistant.kick.subscription.SubscribersDataRepository;
import io.github.opendonationassistant.kick.webhook.KickEventsWebhook.KickRewardPayload;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

public class KickReward {

  private static final String SYSTEM = "kick";
  private static final String EVENT_TYPE = "reward";
  private static final int MAX_REASON_LENGTH = 150;

  public enum RefundResult {
    REFUNDED,
    ALREADY_RESOLVED,
    FAILED,
  }

  private final ODALogger log = new ODALogger(this);
  private final KickRewardData data;
  private final KickAccount account;
  private final MediaRPC media;
  private final KickRewardAccessRule accessRule;

  public KickReward(
    KickRewardData data,
    KickAccount account,
    MediaRPC media,
    SubscribersDataRepository subscribers
  ) {
    this.data = data;
    this.account = account;
    this.media = media;
    this.accessRule = new KickRewardAccessRule(data.allowRule(), subscribers);
  }

  public KickRewardData data() {
    return data;
  }

  public KickAccount account() {
    return account;
  }

  public KickRewardAccessRule accessRule() {
    return accessRule;
  }

  public String recipientId() {
    return account.data().recipientId();
  }

  public CompletableFuture<Void> execute(KickRewardPayload payload) {
    if (!isPending(payload)) {
      return CompletableFuture.completedFuture(null).thenRun(() ->
        publishEvent(payload)
      );
    }
    var denial = accessRule.denial(
      recipientId(),
      new KickRewardAccessRule.Redeemer(
        payload.redeemer().id(),
        payload.redeemer().username()
      ),
      payload.broadcaster().id()
    );
    if (denial != null) {
      logDenied(payload, denial);
      return denyAccess(payload.redemptionId(), payload.redeemer().username());
    }
    return addMedia(
      payload.redemptionId(),
      payload.input(),
      payload.redeemer().username(),
      payload.reward().title()
    ).thenRun(() -> publishEvent(payload));
  }

  private void logDenied(
    KickRewardPayload payload,
    KickRewardAccessRule.Denial denial
  ) {
    log.info(
      "Reward activation denied by the access rule",
      Map.of(
        "recipientId",
        recipientId(),
        "rewardId",
        Objects.toString(payload.reward().id(), ""),
        "mode",
        Objects.toString(data.allowRule().mode(), ""),
        "requester",
        Objects.toString(payload.redeemer().username(), ""),
        "redemptionId",
        Objects.toString(payload.redemptionId(), ""),
        "deniedBy",
        denial.label()
      )
    );
  }

  private void publishEvent(KickRewardPayload payload) {
    account.sendEvent(rewardEvent(payload), EVENT_TYPE);
  }

  private KickRewardEvent rewardEvent(KickRewardPayload payload) {
    return new KickRewardEvent(
      redemptionEventId(payload),
      recipientId(),
      payload.redeemer().username(),
      payload.reward().title(),
      payload.reward().id(),
      payload.input(),
      payload.status(),
      payload.reward().cost(),
      payload.redeemer().id(),
      Instant.now()
    );
  }

  private String redemptionEventId(KickRewardPayload payload) {
    var identity = new StringBuilder()
      .append(recipientId())
      .append(':')
      .append(payload.reward().id())
      .append(':')
      .append(payload.redeemer().id())
      .append(':')
      .append(payload.input())
      .append(':')
      .append(payload.status());
    var redemptionId = payload.redemptionId();
    if (redemptionId != null && !redemptionId.isBlank()) {
      identity.append(':').append(redemptionId);
    }
    return UUID.nameUUIDFromBytes(
      identity.toString().getBytes(StandardCharsets.UTF_8)
    ).toString();
  }

  private static boolean isPending(KickRewardPayload payload) {
    return "pending".equalsIgnoreCase(payload.status());
  }

  public CompletableFuture<Void> addMedia(
    @Nullable String redemptionId,
    String input,
    String requester,
    String rewardTitle
  ) {
    if (redemptionId == null || redemptionId.isBlank()) {
      log.error(
        "Can't add media: reward redemption has no id",
        Map.of(
          "recipientId",
          recipientId(),
          "rewardId",
          data.id(),
          "requester",
          Objects.toString(requester, "")
        )
      );
      return sendNotice(
        failureMessage(rewardTitle, requester, null, RefundResult.FAILED)
      );
    }
    final CompletableFuture<MediaRPC.@Nullable AddMediaResponse> pending;
    try {
      pending = media.add(
        new MediaRPC.AddMediaRequest(
          redemptionId,
          input,
          requester,
          recipientId(),
          SYSTEM
        )
      );
    } catch (RuntimeException e) {
      logMediaFailure(redemptionId, e);
      return decline(redemptionId, rewardTitle, requester, null);
    }
    return pending
      .thenCompose(response -> {
        var mediaId = response == null ? null : response.id();
        if (mediaId == null || mediaId.isBlank()) {
          var reason = Optional.ofNullable(response)
            .map(MediaRPC.AddMediaResponse::message)
            .filter(message -> !message.isBlank())
            .orElse(null);
          log.warn(
            "Media was not added from reward",
            Map.of(
              "redemptionId",
              redemptionId,
              "recipientId",
              recipientId(),
              "rewardId",
              data.id(),
              "message",
              Objects.toString(reason, "empty response")
            )
          );
          return decline(redemptionId, rewardTitle, requester, reason);
        }
        log.info(
          "Added media from reward",
          Map.of(
            "mediaId",
            mediaId,
            "redemptionId",
            redemptionId,
            "recipientId",
            recipientId(),
            "rewardId",
            data.id()
          )
        );
        return CompletableFuture.<Void>completedFuture(null);
      })
      .exceptionallyCompose(error -> {
        logMediaFailure(redemptionId, error);
        return decline(redemptionId, rewardTitle, requester, null);
      });
  }

  private void logMediaFailure(String redemptionId, Throwable error) {
    log.error(
      "Failed to add media from reward",
      Map.of(
        "redemptionId",
        redemptionId,
        "recipientId",
        recipientId(),
        "rewardId",
        data.id(),
        "error",
        Objects.toString(error.getMessage(), "unknown error")
      )
    );
  }

  private CompletableFuture<Void> decline(
    String redemptionId,
    String rewardTitle,
    String requester,
    @Nullable String reason
  ) {
    return reject(redemptionId, result ->
      failureMessage(rewardTitle, requester, reason, result)
    );
  }

  public CompletableFuture<Void> denyAccess(
    String redemptionId,
    String requester
  ) {
    return reject(redemptionId, result -> denialMessage(requester, result));
  }

  private CompletableFuture<Void> reject(
    String redemptionId,
    Function<RefundResult, String> notice
  ) {
    return account
      .client()
      .thenCompose(kick ->
        refund(kick, redemptionId).thenCompose(result ->
          sendNotice(notice.apply(result))
        )
      )
      .exceptionally(error -> {
        logRefundFailure(redemptionId, error);
        return null;
      });
  }

  private CompletableFuture<RefundResult> refund(
    KickClient kick,
    String redemptionId
  ) {
    try {
      return kick
        .rejectRedemption(redemptionId)
        .handle((response, error) -> {
          if (error != null) {
            logRefundFailure(redemptionId, error);
            return RefundResult.FAILED;
          }
          return refundResult(redemptionId, response);
        });
    } catch (RuntimeException e) {
      logRefundFailure(redemptionId, e);
      return CompletableFuture.completedFuture(RefundResult.FAILED);
    }
  }

  private void logRefundFailure(String redemptionId, Throwable error) {
    log.error(
      "Failed to return reward points",
      Map.of(
        "recipientId",
        recipientId(),
        "redemptionId",
        redemptionId,
        "error",
        Objects.toString(error.getMessage(), "unknown error")
      )
    );
  }

  private RefundResult refundResult(
    String redemptionId,
    DataWrapper<List<FailedRedemption>> response
  ) {
    var envelope = Optional.ofNullable(response).map(DataWrapper::data);
    if (envelope.isEmpty()) {
      log.error(
        "Kick reject response had no data",
        Map.of("recipientId", recipientId(), "redemptionId", redemptionId)
      );
      return RefundResult.FAILED;
    }
    var failures = envelope.get();
    if (failures.isEmpty()) {
      log.info(
        "Returned reward points",
        Map.of("recipientId", recipientId(), "redemptionId", redemptionId)
      );
      return RefundResult.REFUNDED;
    }
    var reasons = failures
      .stream()
      .map(it -> Objects.toString(it.reason(), "unknown"))
      .toList();
    if (reasons.stream().anyMatch("NOT_PENDING"::equalsIgnoreCase)) {
      log.info(
        "Redemption was already resolved, skipping the decline",
        Map.of("recipientId", recipientId(), "redemptionId", redemptionId)
      );
      return RefundResult.ALREADY_RESOLVED;
    }
    log.error(
      "Kick did not reject the reward redemption",
      Map.of(
        "recipientId",
        recipientId(),
        "redemptionId",
        redemptionId,
        "reasons",
        reasons.toString()
      )
    );
    return RefundResult.FAILED;
  }

  private CompletableFuture<Void> sendNotice(String content) {
    try {
      return account
        .chat()
        .sendMessage(content)
        .handle((response, error) -> {
          if (error != null) {
            logChatFailure(error);
            return null;
          }
          var sent = Optional.ofNullable(response)
            .map(DataWrapper::data)
            .map(SendChatMessageResponse::isSent)
            .orElse(null);
          if (!Boolean.TRUE.equals(sent)) {
            log.warn(
              "Kick did not send the reward failure message",
              Map.of("recipientId", recipientId(), "rewardId", data.id())
            );
          }
          return null;
        });
    } catch (RuntimeException e) {
      logChatFailure(e);
      return CompletableFuture.completedFuture(null);
    }
  }

  private void logChatFailure(Throwable error) {
    log.error(
      "Failed to report reward failure in chat",
      Map.of(
        "recipientId",
        recipientId(),
        "rewardId",
        data.id(),
        "error",
        Objects.toString(error.getMessage(), "unknown error")
      )
    );
  }

  private static String failureMessage(
    String rewardTitle,
    String requester,
    @Nullable String reason,
    RefundResult result
  ) {
    var message =
      "@" + requester + ", не удалось добавить награду «" + rewardTitle + "»";
    if (reason != null && !reason.isBlank()) {
      message += ": " + truncate(reason, MAX_REASON_LENGTH);
    }
    return message + failureSuffix(result);
  }

  private static String denialMessage(String requester, RefundResult result) {
    return (
      "@" +
      requester +
      ", награда недоступна: этот заказ доступен не всем зрителям" +
      denialSuffix(result)
    );
  }

  private static String failureSuffix(RefundResult result) {
    return switch (result) {
      case REFUNDED -> ". Баллы за награду возвращены.";
      case ALREADY_RESOLVED -> ". Награда уже была обработана.";
      case FAILED -> ". Баллы вернуть автоматически не удалось, обратитесь к стримеру.";
    };
  }

  private static String denialSuffix(RefundResult result) {
    return switch (result) {
      case REFUNDED -> ". Баллы возвращены.";
      case ALREADY_RESOLVED -> ". Награда уже была обработана.";
      case FAILED -> ". Баллы вернуть автоматически не удалось, обратитесь к стримеру.";
    };
  }

  private static String truncate(String value, int maxLength) {
    return value.length() <= maxLength
      ? value
      : value.substring(0, maxLength) + "…";
  }
}
