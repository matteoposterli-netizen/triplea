package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The cap on the US transports and the US troops first on the British bridge: off by default. */
class TrasportiUsaTest extends AbstractClientSettingTestCase {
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
  void theSwitchesOffAndInNoBox() {
    for (final StrategaInterruttori s :
        List.of(
            StrategaInterruttori.TETTO_TRASPORTI_USA,
            StrategaInterruttori.PRECEDENZA_USA_PONTE,
            StrategaInterruttori.TETTO_TRUPPE_USA)) {
      assertThat(s.predefinito()).isFalse();
      assertThat(StrategaInterruttori.of(s.id())).contains(s);
      assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(s);
      assertThat(Stratega.ALLEATI_FORTI).doesNotContain(s);
      assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(s);
    }
  }

  @Test
  void thePureRules() {
    assertThat(TrasportiUsa.massimo()).isEqualTo(10);
    assertThat(TrasportiUsa.ammessi(7, 10)).isEqualTo(3);
    assertThat(TrasportiUsa.ammessi(12, 10)).isZero();
    // 11 of cargo on transports of 5: three transports, at most the empty ones
    assertThat(TrasportiUsa.riservati(11, 5, 8)).isEqualTo(3);
    assertThat(TrasportiUsa.riservati(11, 5, 2)).isEqualTo(2);
    assertThat(TrasportiUsa.riservati(0, 5, 8)).isZero();
  }

  @Test
  void theCapOnlyForTheUsaWithTheSwitchOn() {
    assertThat(TrasportiUsa.acquistabili(data, player("Americans"))).isEqualTo(Integer.MAX_VALUE);
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "tetto_trasporti_usa");
    final int owned = ForzaSbarco.trasporti(data, player("Americans")).size();
    assertThat(TrasportiUsa.acquistabili(data, player("Americans")))
        .isEqualTo(Math.max(0, 10 - owned));
    assertThat(TrasportiUsa.acquistabili(data, player("British"))).isEqualTo(Integer.MAX_VALUE);
  }

  @Test
  void newTransportsFollowTheTroopsOnlyForTheUsaWithTheSwitchOn() {
    assertThat(TrasportiUsa.seguonoLeTruppe(data, player("Americans"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "tetto_truppe_usa");
    assertThat(TrasportiUsa.seguonoLeTruppe(data, player("Americans"))).isTrue();
    assertThat(TrasportiUsa.seguonoLeTruppe(data, player("British"))).isFalse();
  }

  @Test
  void theEmptyTransportsOnTheirWayBackCountTheOnesInPortDoNot() {
    final Territory port = data.getMap().getTerritoryOrNull("101 Sea Zone");
    final Territory next =
        data
            .getMap()
            .getNeighbors(port, games.strategy.triplea.delegate.Matches.territoryIsWater())
            .stream()
            .filter(SbarcoConcentrato.libera(player("Americans")))
            .findFirst()
            .orElseThrow();
    final int before =
        TrasportiUsa.caricoDiRitorno(data, player("Americans"), java.util.Set.of(port));
    final List<Unit> two =
        data.getUnitTypeList().getUnitTypeOrThrow("transport").create(2, player("Americans"));
    data.performChange(games.strategy.engine.data.changefactory.ChangeFactory.addUnits(next, two));
    assertThat(TrasportiUsa.caricoDiRitorno(data, player("Americans"), java.util.Set.of(port)))
        .isEqualTo(before + TrasportiUsa.portata(two));
    assertThat(
            TrasportiUsa.caricoDiRitorno(data, player("Americans"), java.util.Set.of(port, next)))
        .isEqualTo(before);
  }

  @Test
  void atTheCapTheTroopsWaitForAFullLoadOfTheFleet() {
    final List<Unit> transports =
        data.getUnitTypeList().getUnitTypeOrThrow("transport").create(3, player("Americans"));
    final int capacity = transports.get(0).getUnitAttachment().getTransportCapacity();
    assertThat(TrasportiUsa.portata(transports)).isEqualTo(3 * capacity);
    assertThat(TrasportiUsa.portata(List.of())).isZero();
  }

  @Test
  void theBridgeLeavesTheTransportsTheUsTroopsFill() {
    final Territory zone = data.getMap().getTerritoryOrNull("101 Sea Zone");
    final Unit first = ForzaSbarco.trasporti(data, player("Americans")).get(0);
    final List<Unit> open = new ArrayList<>(List.of(first));
    TrasportiUsa.riserva(data, player("British"), player("Americans"), zone, open);
    assertThat(open).containsExactly(first);
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "precedenza_usa_ponte");
    TrasportiUsa.riserva(data, player("British"), player("Americans"), zone, open);
    // US troops stand in Eastern United States
    assertThat(open).isEmpty();
  }

  private GamePlayer player(final String n) {
    return data.getPlayerList().getPlayerId(n);
  }
}
