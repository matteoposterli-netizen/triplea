package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Step SCRAMBLE: the switch off by default and in the Allies' box, on only for the alliance that
 * turns it on; the British fighters of the United Kingdom can scramble to 110 Sea Zone (map rule).
 */
class ScrambleDifesaTest extends AbstractClientSettingTestCase {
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
  void theSwitchOffByDefaultAndPerAlliance() {
    assertThat(StrategaInterruttori.SCRAMBLE_DIFESA.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("scramble_difesa"))
        .contains(StrategaInterruttori.SCRAMBLE_DIFESA);
    // 23/12, Matteo: in the "Alleati consigliati" box
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(StrategaInterruttori.SCRAMBLE_DIFESA);
    assertThat(ForzaSbarco.scrambleDifesa(data, player("British"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "scramble_difesa");
    assertThat(ForzaSbarco.scrambleDifesa(data, player("British"))).isTrue();
    assertThat(ForzaSbarco.scrambleDifesa(data, player("Americans"))).isTrue();
    assertThat(ForzaSbarco.scrambleDifesa(data, player("Germans"))).isFalse();
    assertThat(ForzaSbarco.scrambleDifesa(data, null)).isFalse();
  }

  @Test
  void theBritishFightersOfLondonDefend110SeaZone() {
    final List<Unit> planes =
        AlleatiR5.scramble(
            data, player("British"), data.getMap().getTerritoryOrNull("110 Sea Zone"));
    assertThat(planes).isNotEmpty().allMatch(Matches.unitIsAir());
    // the two British fighters and the French one based in the United Kingdom
    assertThat(planes).hasSize(3);
    assertThat(planes).anyMatch(u -> u.getOwner().getName().equals("British"));
  }

  private GamePlayer player(final String n) {
    return data.getPlayerList().getPlayerId(n);
  }
}
