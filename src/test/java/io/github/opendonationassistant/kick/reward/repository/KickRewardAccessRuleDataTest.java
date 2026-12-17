package io.github.opendonationassistant.kick.reward.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.micronaut.serde.ObjectMapper;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;

public class KickRewardAccessRuleDataTest {

  @Test
  public void treatsAnAbsentPropertyAsAllowingEveryone() {
    var rule = KickRewardAccessRuleData.from(null);

    assertEquals(KickRewardAccessRuleData.MODE_ALL, rule.resolvedMode());
    assertEquals(List.of(), rule.roles());
    assertEquals(List.of(), rule.users());
    assertEquals(List.of(), rule.excludedUsers());
  }

  @Test
  public void treatsANonObjectPropertyAsAllowingEveryone() {
    var rule = KickRewardAccessRuleData.from("{\"mode\":\"selected\"}");

    assertEquals(KickRewardAccessRuleData.MODE_ALL, rule.resolvedMode());
  }

  @Test
  public void parsesTheConfiguredLists() {
    var rule = KickRewardAccessRuleData.from(
      Map.of(
        "mode",
        "selected",
        "roles",
        List.of("broadcaster", "subscriber"),
        "users",
        List.of("nick1", "nick2"),
        "excludedUsers",
        List.of("badnick")
      )
    );

    assertEquals(KickRewardAccessRuleData.MODE_SELECTED, rule.resolvedMode());
    assertEquals(List.of("broadcaster", "subscriber"), rule.roles());
    assertEquals(List.of("nick1", "nick2"), rule.users());
    assertEquals(List.of("badnick"), rule.excludedUsers());
  }

  @Test
  public void parsesAnEmptyObjectAsAllowingEveryone() {
    var rule = KickRewardAccessRuleData.from(Map.of());

    assertEquals(KickRewardAccessRuleData.MODE_ALL, rule.mode());
    assertEquals(List.of(), rule.roles());
    assertEquals(List.of(), rule.users());
    assertEquals(List.of(), rule.excludedUsers());
    assertEquals(KickRewardAccessRuleData.MODE_ALL, rule.resolvedMode());
  }

  @Test
  public void resolvesLegacyAndUnknownModesToAll() {
    assertEquals(
      KickRewardAccessRuleData.MODE_ALL,
      new KickRewardAccessRuleData(
        "role",
        List.of("subscriber"),
        List.of(),
        List.of()
      ).resolvedMode()
    );
    assertEquals(
      KickRewardAccessRuleData.MODE_ALL,
      new KickRewardAccessRuleData(
        "users",
        List.of(),
        List.of("viewer"),
        List.of()
      ).resolvedMode()
    );
    assertEquals(
      KickRewardAccessRuleData.MODE_ALL,
      new KickRewardAccessRuleData(
        "selected-ish",
        List.of(),
        List.of(),
        List.of()
      ).resolvedMode()
    );
  }

  @Test
  public void ignoresEntriesThatAreNotStrings() {
    var properties = new LinkedHashMap<String, Object>();
    properties.put("mode", "selected");
    properties.put("users", List.of("nick", 5));
    properties.put("roles", "subscriber");
    properties.put("excludedUsers", List.of());

    var rule = KickRewardAccessRuleData.from(properties);

    assertEquals(List.of("nick"), rule.users());
    assertEquals(List.of(), rule.roles());
    assertEquals(List.of(), rule.excludedUsers());
  }

  @Test
  public void readsAModeThatIsNotAStringAsItsText() {
    assertEquals(
      "5",
      KickRewardAccessRuleData.from(Map.of("mode", 5)).mode()
    );
  }

  @Test
  public void defaultsAMissingRewardRuleToAllowingAll() throws IOException {
    var data = ObjectMapper
      .getDefault()
      .readValue(
        "{\"id\":\"r\",\"accountId\":\"a\",\"widgetId\":\"w\",\"type\":\"media\"}",
        KickRewardData.class
      );

    assertEquals(
      KickRewardAccessRuleData.allowingAll(),
      Objects.requireNonNull(data).allowRule()
    );
  }

  @Test
  public void defaultRuleAllowsEveryone() {
    var rule = KickRewardAccessRuleData.allowingAll();

    assertEquals(KickRewardAccessRuleData.MODE_ALL, rule.mode());
    assertEquals(List.of(), rule.roles());
    assertEquals(List.of(), rule.users());
    assertEquals(List.of(), rule.excludedUsers());
  }
}
