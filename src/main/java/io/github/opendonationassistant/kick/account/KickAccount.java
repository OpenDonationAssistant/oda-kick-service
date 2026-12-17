package io.github.opendonationassistant.kick.account;

import com.fasterxml.uuid.Generators;
import io.github.opendonationassistant.commons.logging.ODALogger;
import io.github.opendonationassistant.events.HasRecipientId;
import io.github.opendonationassistant.integration.KickClient;
import io.github.opendonationassistant.integration.KickClientFactory;
import io.github.opendonationassistant.integration.KickDataClient;
import io.github.opendonationassistant.integration.media.MediaRPC;
import io.github.opendonationassistant.kick.chat.KickChat;
import io.github.opendonationassistant.kick.events.KickChannelFollowEvent;
import io.github.opendonationassistant.kick.events.KickChannelSubscribeEvent;
import io.github.opendonationassistant.kick.events.KickChannelSubscriptionGiftEvent;
import io.github.opendonationassistant.kick.events.KickKicksGiftedEvent;
import io.github.opendonationassistant.kick.events.KickStreamMetadataUpdatedEvent;
import io.github.opendonationassistant.kick.events.KickStreamStartedEvent;
import io.github.opendonationassistant.kick.reward.repository.KickReward;
import io.github.opendonationassistant.kick.reward.repository.KickRewardAccessRuleData;
import io.github.opendonationassistant.kick.reward.repository.KickRewardData;
import io.github.opendonationassistant.kick.reward.repository.KickRewardDataRepository;
import io.github.opendonationassistant.kick.subscription.SubscribersData;
import io.github.opendonationassistant.kick.subscription.SubscribersDataRepository;
import io.github.opendonationassistant.rabbit.RabbitClient;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

public class KickAccount {

  private final ODALogger log = new ODALogger(this);
  private final KickAccountData data;
  private final KickRewardDataRepository rewardRepository;
  private final KickClientFactory kickFactory;
  private final MediaRPC media;
  private final SubscribersDataRepository subscribers;
  private final RabbitClient eventsRabbit;
  private final KickChat chat;

  public KickAccount(
    KickRewardDataRepository rewardRepository,
    KickClientFactory kickFactory,
    MediaRPC media,
    SubscribersDataRepository subscribers,
    RabbitClient eventsRabbit,
    KickAccountData data
  ) {
    this.kickFactory = kickFactory;
    this.rewardRepository = rewardRepository;
    this.media = media;
    this.subscribers = subscribers;
    this.eventsRabbit = eventsRabbit;
    this.data = data;
    this.chat = new KickChat(
      kickFactory,
      data.recipientId(),
      data.refreshTokenId(),
      data.kickId()
    );
  }

  public KickAccountData data() {
    return data;
  }

  public KickChat chat() {
    return chat;
  }

  public CompletableFuture<KickClient> client() {
    return kickFactory.create(data.recipientId(), data.refreshTokenId());
  }

  public Stream<KickReward> getRewardsForWidget(String widgetId) {
    return rewardRepository
      .findByWidgetId(widgetId)
      .stream()
      .map(this::convert);
  }

  public Optional<KickReward> reward(String rewardId) {
    return rewardRepository.findById(rewardId).map(this::convert);
  }

  private KickReward convert(KickRewardData reward) {
    return new KickReward(reward, this, media, subscribers);
  }

  public void handleFollow(String username) {
    var event = new KickChannelFollowEvent(
      Generators.timeBasedEpochGenerator().generate().toString(),
      data.recipientId(),
      username,
      Instant.now()
    );
    sendEvent(event, "follow");
  }

  public void handleSubscription(
    String kickUserId,
    String username,
    Integer duration,
    Instant createdAt,
    Instant expiresAt
  ) {
    var event = new KickChannelSubscribeEvent(
      Generators.timeBasedEpochGenerator().generate().toString(),
      data.recipientId(),
      username,
      duration,
      createdAt
    );
    sendEvent(event, "subscription");
    recordSubscriber(kickUserId, username, expiresAt);
  }

  public void handleStreamChange(
    String title,
    String thumbnailUrl,
    Instant startedAt
  ) {
    var event = new KickStreamStartedEvent(
      Generators.timeBasedEpochGenerator().generate().toString(),
      data.recipientId(),
      title,
      thumbnailUrl,
      startedAt
    );
    sendEvent(event, "stream");
  }

  public void handleSubscriptionGift(
    @Nullable String username,
    Integer amount,
    Instant createdAt,
    List<Subscriber> giftees,
    Instant expiresAt
  ) {
    var event = new KickChannelSubscriptionGiftEvent(
      Generators.timeBasedEpochGenerator().generate().toString(),
      data.recipientId(),
      Objects.toString(username, ""),
      amount,
      createdAt
    );
    sendEvent(event, "subscription gift");
    giftees.forEach(giftee ->
      recordSubscriber(giftee.kickUserId(), giftee.username(), expiresAt)
    );
  }

  private void recordSubscriber(
    String kickUserId,
    String username,
    Instant expiresAt
  ) {
    var recipientId = data.recipientId();
    try {
      subscribers.upsert(
        SubscribersData.idOf(recipientId, kickUserId),
        recipientId,
        kickUserId,
        username,
        expiresAt,
        Instant.now()
      );
    } catch (RuntimeException e) {
      log.error(
        "Failed to cache the kick subscriber",
        Map.of(
          "recipientId",
          Objects.toString(recipientId, ""),
          "kickUserId",
          kickUserId,
          "error",
          Objects.toString(e.getMessage(), "unknown error")
        )
      );
    }
  }

  public void handleMetadataUpdate(
    String title,
    String category,
    String language
  ) {
    var event = new KickStreamMetadataUpdatedEvent(
      Generators.timeBasedEpochGenerator().generate().toString(),
      data.recipientId(),
      title,
      category,
      language
    );
    sendEvent(event, "metadata update");
  }

  public void handleKicksGifted(
    String senderUsername,
    String giftName,
    String giftType,
    String giftTier,
    Integer amount,
    Instant createdAt
  ) {
    var event = new KickKicksGiftedEvent(
      Generators.timeBasedEpochGenerator().generate().toString(),
      data.recipientId(),
      senderUsername,
      giftName,
      giftType,
      giftTier,
      amount,
      createdAt
    );
    sendEvent(event, "kicks gifted");
  }

  public void sendEvent(HasRecipientId event, String type) {
    try {
      eventsRabbit.sendEvent(event);
    } catch (Exception e) {
      log.error(
        "Failed to send %s event".formatted(type),
        Map.of(
          "error",
          Optional.ofNullable(e.getMessage()).orElse("Unknown error"),
          "recipientId",
          data.recipientId()
        )
      );
    }
  }

  public CompletableFuture<Void> syncReward(
    String widgetId,
    String type,
    String title,
    Integer cost,
    KickRewardAccessRuleData allowRule
  ) {
    var settings = new RewardSettings(
      widgetId,
      type,
      title,
      cost,
      allowRule
    );
    var existing = rewardRepository
      .findByWidgetId(widgetId)
      .stream()
      .filter(reward -> type.equals(reward.type()))
      .toList();
    return kickFactory
      .create(data.recipientId(), data.refreshTokenId())
      .thenCompose(kick ->
        existing.isEmpty()
          ? createReward(kick, settings)
          : updateRewards(kick, existing, settings)
      );
  }

  private CompletableFuture<Void> createReward(
    KickClient kick,
    RewardSettings settings
  ) {
    return kick
      .createReward(
        new KickDataClient.RewardRequest(
          settings.title(),
          "",
          settings.cost(),
          true,
          null
        )
      )
      .thenAccept(it -> {
        var created = it.data();
        if (created == null) {
          log.error(
            "Kick createReward response had no data",
            Map.of("recipientId", data.recipientId())
          );
          return;
        }
        rewardRepository.save(
          new KickRewardData(
            created.id(),
            data.id(),
            settings.widgetId(),
            settings.type(),
            settings.allowRule()
          )
        );
      });
  }

  private CompletableFuture<Void> updateRewards(
    KickClient kick,
    List<KickRewardData> rewards,
    RewardSettings settings
  ) {
    var request = new KickDataClient.RewardUpdateRequest(
      settings.title(),
      settings.cost()
    );
    return CompletableFuture.allOf(
      rewards
        .stream()
        .map(reward -> kick.updateReward(reward.id(), request))
        .toArray(CompletableFuture<?>[]::new)
    );
  }

  public CompletableFuture<Void> updateRewardsAllowRule(
    String widgetId,
    KickRewardAccessRuleData allowRule
  ) {
    rewardRepository
      .findByWidgetId(widgetId)
      .forEach(reward ->
        rewardRepository.update(
          new KickRewardData(
            reward.id(),
            reward.accountId(),
            reward.widgetId(),
            reward.type(),
            allowRule
          )
        )
      );
    return CompletableFuture.completedFuture(null);
  }

  private record RewardSettings(
    String widgetId,
    String type,
    String title,
    Integer cost,
    KickRewardAccessRuleData allowRule
  ) {}

  public record Subscriber(
    String kickUserId,
    String username
  ) {}
}
