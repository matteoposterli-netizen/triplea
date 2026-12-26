package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.Territory;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SbarcoPrestoTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    for (final String n : List.of("Americans", "British", "Germans")) {
      Stratega.registra(data, data.getPlayerList().getPlayerId(n));
    }
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInTheAlliesBoxAndOnlyForTheLandingNations() {
    final StrategaInterruttori s = StrategaInterruttori.SBARCO_PRESTO;
    assertThat(s.acceso(data.getProperties(), "Allies")).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    assertThat(SbarcoPresto.attiva(data, data.getPlayerList().getPlayerId("Americans"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "sbarco_presto");
    assertThat(SbarcoPresto.attiva(data, data.getPlayerList().getPlayerId("Americans"))).isTrue();
    assertThat(SbarcoPresto.attiva(data, data.getPlayerList().getPlayerId("British"))).isTrue();
    assertThat(SbarcoPresto.attiva(data, data.getPlayerList().getPlayerId("Germans"))).isFalse();
  }

  @Test
  void onlyTheZonesHalfTheForceReachesThisTurnInTheOrderGiven() {
    final SbarcoPresto.Config c = SbarcoPresto.Config.get();
    final List<Territory> zones =
        List.of(zone("109 Sea Zone"), zone("104 Sea Zone"), zone("91 Sea Zone"));
    final Map<Territory, Integer> reach = Map.of(zones.get(0), 0, zones.get(1), 5, zones.get(2), 7);
    assertThat(SbarcoPresto.vicine(zones, reach::get, 7, c))
        .containsExactly(zones.get(1), zones.get(2));
    assertThat(SbarcoPresto.vicine(zones, reach::get, 12, c)).containsExactly(zones.get(2));
    assertThat(SbarcoPresto.vicine(zones, reach::get, 20, c)).isEmpty();
  }

  @Test
  void theZonesThatSeeATargetTheCargoBeatsComeFirst() {
    final Territory a = zone("123 Sea Zone");
    final Territory b = zone("91 Sea Zone");
    final Territory c = zone("104 Sea Zone");
    assertThat(SbarcoPresto.ordine(List.of(a, b, c), Map.of(b, 9.0, c, 12.0)))
        .containsExactly(c, b);
    assertThat(SbarcoPresto.ordine(List.of(a, b, c), Map.of())).containsExactly(a, b, c);
  }

  private Territory zone(final String name) {
    return data.getMap().getTerritoryOrThrow(name);
  }
}
