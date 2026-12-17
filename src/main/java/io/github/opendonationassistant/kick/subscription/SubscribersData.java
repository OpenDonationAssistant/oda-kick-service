package io.github.opendonationassistant.kick.subscription;

import io.micronaut.data.annotation.Id;
import io.micronaut.data.annotation.MappedEntity;
import java.time.Instant;

@MappedEntity("subscribers")
public record SubscribersData(
  @Id String id,
  String recipientId,
  String kickUserId,
  String username,
  Instant expiresAt,
  Instant updatedAt
) {
  public static String idOf(String recipientId, String kickUserId) {
    return recipientId + ':' + kickUserId;
  }

  public boolean activeAt(Instant moment) {
    return expiresAt.isAfter(moment);
  }
}
