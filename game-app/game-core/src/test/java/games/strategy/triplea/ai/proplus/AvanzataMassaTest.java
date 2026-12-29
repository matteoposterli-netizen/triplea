package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The mass advance: off by default, only where the force wins and then holds. */
class AvanzataMassaTest extends AbstractClientSettingTestCase {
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
    final StrategaInterruttori s = StrategaInterruttori.AVANZATA_MASSA;
    assertThat(s.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    assertThat(AvanzataMassa.attiva(data, player("Americans"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "avanzata_massa");
    assertThat(AvanzataMassa.attiva(data, player("Americans"))).isTrue();
    assertThat(AvanzataMassa.attiva(data, player("British"))).isTrue();
    assertThat(AvanzataMassa.attiva(data, player("Germans"))).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains(AvanzataMassa.TIPO);
    assertThat(RegistroDecisioni.MOTIVI)
        .contains(
            "AVANZATA_ATTACCO",
            "AVANZATA_ATTESA",
            "AVANZATA_RINUNCIA",
            "AVANZATA_SEGUE",
            "AVANZATA_NON_SEGUE");
  }

  @Test
  void theForceGoesWhereItWinsAndThenHolds() {
    final AvanzataMassa.Config c = AvanzataMassa.Config.get();
    assertThat(AvanzataMassa.avanza(90, 40, 0, c)).isTrue();
    // it does not hold for sure, but taking it back is dear
    assertThat(AvanzataMassa.avanza(90, 95, 60, c)).isTrue();
    assertThat(AvanzataMassa.avanza(90, 95, 20, c)).isFalse();
    assertThat(AvanzataMassa.avanza(60, 0, 100, c)).isFalse();
  }

  @Test
  void prudentIsOffByDefaultAndInTheAlliesBox() {
    final StrategaInterruttori s = StrategaInterruttori.AVANZATA_PRUDENTE;
    assertThat(s.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "avanzata_massa");
    assertThat(AvanzataMassa.config(data, player("Americans")))
        .isEqualTo(AvanzataMassa.Config.get());
    StrategaInterruttori.accendi(
        data.getProperties(), "Allies", "avanzata_massa,avanzata_prudente");
    assertThat(AvanzataMassa.config(data, player("Americans")).prudente()).isTrue();
    assertThat(AvanzataMassa.config(data, player("British")).prudente()).isTrue();
  }

  @Test
  void prudentStaysWhereTheRetakeIsAlmostSureAndCheap() {
    final AvanzataMassa.Config base = AvanzataMassa.Config.get();
    final AvanzataMassa.Config c = base.prudenti();
    assertThat(AvanzataMassa.avanza(90, 95, 60, base)).isTrue();
    assertThat(AvanzataMassa.avanza(90, 95, 60, c)).isFalse();
    // dear enough, or not almost sure: as before
    assertThat(AvanzataMassa.avanza(90, 95, 75, c)).isTrue();
    assertThat(AvanzataMassa.avanza(90, 89, 60, c)).isTrue();
    assertThat(AvanzataMassa.avanza(90, 40, 0, c)).isTrue();
    assertThat(AvanzataMassa.avanza(90, 80, 40, c)).isFalse();
  }

  @Test
  void theAllysTroopsPromisedToTheAdvanceAreNotPromisedTwice() {
    final GamePlayer usa = player("Americans");
    final GamePlayer uk = player("British");
    final var london = data.getMap().getTerritoryOrNull("United Kingdom");
    final var egypt = data.getMap().getTerritoryOrNull("Egypt");
    final var rome = data.getMap().getTerritoryOrNull("Southern Italy");
    final var units = london.getUnits().stream().filter(u -> u.isOwnedBy(uk)).toList();
    assertThat(units).isNotEmpty();
    final var ids = units.stream().map(u -> u.getId().toString()).toList();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "avanzata_massa");
    AvanzataMassa.prenota(data, usa, egypt, units);
    // switch off: nothing is kept
    assertThat(AvanzataMassa.prenotazione(data, usa)).isNull();
    assertThat(AvanzataMassa.prenotateAltrove(data, usa, rome)).isEmpty();
    StrategaInterruttori.accendi(
        data.getProperties(), "Allies", "avanzata_massa,avanzata_prudente");
    assertThat(AvanzataMassa.prenotateAltrove(data, usa, rome))
        .containsExactlyInAnyOrderElementsOf(ids);
    assertThat(AvanzataMassa.prenotateAltrove(data, usa, egypt)).isEmpty();
    // in the ally's turn: kept only if the place was taken
    assertThat(AvanzataMassa.prenotateDaTenere(data, uk, rome))
        .containsExactlyInAnyOrderElementsOf(units);
    AvanzataMassa.prenota(data, usa, rome, units);
    assertThat(AvanzataMassa.prenotateDaTenere(data, uk, egypt)).isEmpty();
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }
}
