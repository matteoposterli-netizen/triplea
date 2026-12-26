package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The joint landing: off by default, the choice of the landing, the escort the USA count. */
class SbarcoComuneTest extends AbstractClientSettingTestCase {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY,
        profile.toString());
    for (final String n : List.of("Americans", "British", "Germans")) {
      Stratega.registra(data, player(n));
    }
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInTheAlliesBox() {
    final StrategaInterruttori s = StrategaInterruttori.SBARCO_COMUNE;
    assertThat(s.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("sbarco_comune")).contains(s);
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    assertThat(SbarcoComune.inglese(data, player("British"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "sbarco_comune");
    assertThat(SbarcoComune.inglese(data, player("British"))).isTrue();
    assertThat(SbarcoComune.inglese(data, player("Americans"))).isFalse();
    assertThat(SbarcoComune.americana(data, player("Americans"))).isTrue();
    assertThat(SbarcoComune.americana(data, player("Germans"))).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains(SbarcoComune.TIPO);
    assertThat(RegistroDecisioni.MOTIVI)
        .contains("SBARCO_COMUNE_RISERVA", "SBARCO_COMUNE_ESEGUITO", "SBARCO_COMUNE_NESSUNO");
  }

  @Test
  void firstTheLandingThatHoldsOnlyWithTheBritish() {
    final var lost = new SbarcoComune.Candidato("A", 95, 70, 8);
    final var saved = new SbarcoComune.Candidato("B", 80, 30, 4);
    final var safe = new SbarcoComune.Candidato("C", 10, 0, 10);
    final var smaller = new SbarcoComune.Candidato("D", 0, 0, 6);
    assertThat(SbarcoComune.scegli(List.of(lost, safe, saved), 50)).contains(saved);
    assertThat(SbarcoComune.scegli(List.of(lost, smaller, safe), 50)).contains(safe);
    assertThat(SbarcoComune.scegli(List.of(lost), 50)).isEmpty();
  }

  @Test
  void theUsaCountTheBritishShipsInReachOnlyWithTheSwitchOn() {
    final GamePlayer uk = player("British");
    final var zone = data.getMap().getTerritoryOrThrow("109 Sea Zone");
    data.performChange(
        ChangeFactory.addUnits(
            zone, data.getUnitTypeList().getUnitTypeOrThrow("destroyer").create(2, uk)));
    // on this map the USA start neutral
    final GamePlayer us = player("Americans");
    data.performChange(
        ChangeFactory.relationshipChange(
            us,
            uk,
            data.getRelationshipTracker().getRelationshipType(us, uk),
            data.getRelationshipTypeList().getDefaultAlliedRelationship()));
    assertThat(SbarcoComune.scortaInglese(data, player("Americans"), zone)).isEmpty();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "sbarco_comune");
    assertThat(SbarcoComune.scortaInglese(data, player("Americans"), zone))
        .hasSizeGreaterThanOrEqualTo(2)
        .allMatch(u -> u.isOwnedBy(uk));
    assertThat(SbarcoComune.scortaInglese(data, uk, zone)).isEmpty();
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }
}
