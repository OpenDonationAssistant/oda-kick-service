package io.github.opendonationassistant.integration;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.micronaut.core.convert.format.Format;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Delete;
import io.micronaut.http.annotation.Header;
import io.micronaut.http.annotation.Patch;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.serde.annotation.Serdeable;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

@Client("kick-data")
public interface KickDataClient {
  @Post("/public/v1/events/subscriptions")
  CompletableFuture<DataWrapper<List<CreatedSubscription>>> subscribe(
    @Header("Authorization") String token,
    @Body SubscriptionRequest request
  );

  @Delete("/public/v1/events/subscriptions")
  CompletableFuture<Void> unsubscribe(
    @Header("Authorization") String token,
    @QueryValue("id") @Format("multi") List<String> ids
  );

  @Post("/public/v1/channels/rewards")
  CompletableFuture<DataWrapper<Created>> createReward(
    @Header("Authorization") String token,
    @Body RewardRequest request
  );

  @Patch("/public/v1/channels/rewards/{id}")
  CompletableFuture<Void> updateReward(
    @Header("Authorization") String token,
    String id,
    @Body RewardUpdateRequest request
  );

  @Delete("/public/v1/channels/rewards/{id}")
  CompletableFuture<Void> deleteReward(
    @Header("Authorization") String token,
    String id
  );

  @Post("/public/v1/channels/rewards/redemptions/reject")
  CompletableFuture<DataWrapper<List<FailedRedemption>>> rejectRedemptions(
    @Header("Authorization") String token,
    @Body RejectRedemptionsRequest request
  );

  @Post("/public/v1/chat")
  CompletableFuture<DataWrapper<SendChatMessageResponse>> sendChatMessage(
    @Header("Authorization") String token,
    @Body SendChatMessageRequest request
  );

  @Serdeable
  public static record RewardRequest(
    String title,
    String description,
    Integer cost,
    @JsonProperty("is_user_input_required") Boolean isUserInputRequired,
    @Nullable String backgroundColor
  ) {}

  @Serdeable
  public static record RewardUpdateRequest(String title, Integer cost) {}

  @Serdeable
  public static record SubscriptionRequest(
    List<EventSubscription> events,
    String method
  ) {}

  @Serdeable
  public static record CreatedSubscription(
    @JsonProperty("subscription_id") String id,
    String name,
    Integer version
  ) {}

  @Serdeable
  public static record EventSubscription(String name, Integer version) {}

  @Serdeable
  public static record DataWrapper<T>(@Nullable T data) {}

  @Serdeable
  public static record Created(String id) {}

  @Serdeable
  public static record RejectRedemptionsRequest(List<String> ids) {}

  @Serdeable
  public static record FailedRedemption(String id, String reason) {}

  @Serdeable
  public static record SendChatMessageRequest(
    String content,
    String type,
    @JsonProperty("broadcaster_user_id") String broadcasterUserId
  ) {}

  @Serdeable
  public static record SendChatMessageResponse(
    @JsonProperty("is_sent") @Nullable Boolean isSent,
    @JsonProperty("message_id") @Nullable String messageId
  ) {}
}
