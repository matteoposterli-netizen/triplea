package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Step FRONTE COMUNE: the data, the switch off by default and in no box, on only for the USA and
 * the UK, the pure rules of the purchase (transports, planes, escort ship, land pair, UK share).
 */
class FronteComuneTest extends AbstractClientSettingTestCase {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY,
        profile.toString());
    for (final String n : List.of("Americans", "British", "Russians", "Germans")) {
      Stratega.registra(data, player(n));
    }
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(
        games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void theDataAndTheSwitch() {
    final FronteComune.Config c = FronteComune.Config.get();
    assertThat(c.usa()).isEqualTo("Americans");
    assertThat(c.regnoUnito()).isEqualTo("British");
    assertThat(c.trasportiMassimi()).isEqualTo(10);
    assertThat(c.aereiUsa())
        .containsExactly(
            Map.entry("bomber", 3), Map.entry("fighter", 2), Map.entry("tactical_bomber", 2));
    assertThat(c.scortaComune()).isEqualTo(120);
    assertThat(c.quotaOvest()).isEqualTo(50.0);
    assertThat(c.terraSenzaScorta()).containsExactly("infantry", "artillery");
    assertThat(c.terraConScorta()).containsExactly("infantry", "armour");
    assertThat(c.piazzamentoNaviUk()).containsExactly("United Kingdom", "Quebec");
    assertThat(StrategaInterruttori.FRONTE_COMUNE.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(StrategaInterruttori.FRONTE_COMUNE);
    assertThat(FronteComune.attivo(data, player("Americans"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "fronte_comune");
    assertThat(FronteComune.attivo(data, player("Americans"))).isTrue();
    assertThat(FronteComune.attivo(data, player("British"))).isTrue();
    assertThat(FronteComune.attivo(data, player("Russians"))).isFalse();
    assertThat(FronteComune.attivo(data, player("Germans"))).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains("fronte_comune");
    assertThat(RegistroDecisioni.MOTIVI)
        .contains(
            "FRONTE_COMUNE_ACQUISTI_USA",
            "FRONTE_COMUNE_ACQUISTI_UK",
            "FRONTE_COMUNE_SCORTA",
            "FRONTE_COMUNE_SCORTA_NESSUNA");
  }

  @Test
  void theTransportsOfTheRound() {
    final FronteComune.Config c = FronteComune.Config.get();
    // 5 ready to sail at round 4, then 3 more a turn up to 10
    assertThat(FronteComune.obiettivoTrasporti(c, 1)).isEqualTo(3);
    assertThat(FronteComune.obiettivoTrasporti(c, 3)).isEqualTo(5);
    assertThat(FronteComune.obiettivoTrasporti(c, 4)).isEqualTo(8);
    assertThat(FronteComune.obiettivoTrasporti(c, 5)).isEqualTo(10);
    assertThat(FronteComune.obiettivoTrasporti(c, 12)).isEqualTo(10);
    assertThat(FronteComune.trasportiDaComprare(10, 4, 3)).isEqualTo(3);
    assertThat(FronteComune.trasportiDaComprare(10, 9, 3)).isEqualTo(1);
    assertThat(FronteComune.trasportiDaComprare(5, 7, 3)).isZero();
  }

  @Test
  void thePlanesStopAtTheAirForceOfTheData() {
    final Map<String, Integer> wanted = FronteComune.Config.get().aereiUsa();
    assertThat(FronteComune.aereiDaComprare(wanted, Map.of("bomber", 1, "fighter", 1), 1))
        .containsExactly("bomber");
    assertThat(
            FronteComune.aereiDaComprare(
                wanted, Map.of("bomber", 3, "fighter", 1, "tactical_bomber", 0), 2))
        .containsExactly("fighter", "tactical_bomber");
    assertThat(
            FronteComune.aereiDaComprare(
                wanted, Map.of("bomber", 4, "fighter", 2, "tactical_bomber", 2), 1))
        .isEmpty();
  }

  @Test
  void theEscortShipTheLandPairAndTheBritishShare() {
    final FronteComune.Config c = FronteComune.Config.get();
    assertThat(FronteComune.naveDiScorta(true, 0, 0, 50)).isEqualTo("carrier");
    assertThat(FronteComune.naveDiScorta(true, 1, 0, 50)).isEqualTo("battleship");
    assertThat(FronteComune.naveDiScorta(true, 1, 1, 50)).isEqualTo("destroyer");
    assertThat(FronteComune.naveDiScorta(false, 0, 0, 10)).isEqualTo("destroyer");
    // infantry + artillery until the joint escort is there, then infantry + armour
    assertThat(FronteComune.coppiaTerra(c, 100)).containsExactly("infantry", "artillery");
    assertThat(FronteComune.coppiaTerra(c, 120)).containsExactly("infantry", "armour");
    // 36 PU, half to the west, a destroyer (8): 10 PU left, 2 units at 4
    assertThat(FronteComune.truppeUk(36, 50, 8, 4)).isEqualTo(2);
    assertThat(FronteComune.truppeUk(36, 50, 0, 4)).isEqualTo(4);
    assertThat(FronteComune.truppeUk(10, 50, 8, 4)).isZero();
  }

  @Test
  void theZonesNearLondonAndTheJointEscort() {
    final FronteComune.Config c = FronteComune.Config.get();
    final var base = data.getMap().getTerritoryOrNull(c.zonaBase());
    final var near = FronteComune.zoneVicine(data, base, c.raggioBase());
    assertThat(near).contains(base).allMatch(t -> t.isWater());
    assertThat(near.size()).isGreaterThan(5);
    assertThat(FronteComune.scortaComune(data, c, Impegno.costiAcquisto(data, player("British"))))
        .isPositive();
  }

  private GamePlayer player(final String n) {
    return data.getPlayerList().getPlayerId(n);
  }
}
