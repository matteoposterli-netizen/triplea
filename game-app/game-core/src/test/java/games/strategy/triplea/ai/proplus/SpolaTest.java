package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.xml.TestMapGameData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Step SPOLA: the data, the switch off by default and in the Allies' box, the pure rules (free load
 * of a port, a port worth the trip, the stop along the route).
 */
class SpolaTest {
  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();

  @Test
  void theDataAndTheSwitchOffInNoBox() {
    final Spola.Config c = Spola.Config.get();
    assertThat(c.nazioni()).containsExactly("Americans", "British", "Italians");
    assertThat(c.raggio()).isEqualTo(12);
    assertThat(c.caricoMinimo()).isEqualTo(4);
    assertThat(c.sogliaRischio()).isEqualTo(40.0);
    assertThat(c.soloPatriaConOrchestratore()).isTrue();
    assertThat(StrategaInterruttori.SPOLA.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("spola")).contains(StrategaInterruttori.SPOLA);
    // 22/12, Matteo: in the "Alleati consigliati" box (not in the Axis one)
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(StrategaInterruttori.SPOLA);
    assertThat(Stratega.ALLEATI_FORTI).contains(StrategaInterruttori.SPOLA);
    assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(StrategaInterruttori.SPOLA);
    for (final String n : new String[] {"Americans", "British", "Italians", "Germans"}) {
      final GamePlayer p = data.getPlayerList().getPlayerId(n);
      assertThat(Spola.attiva(data, p)).isFalse();
    }
    assertThat(RegistroDecisioni.TIPI).contains("spola_trasporti");
    assertThat(RegistroDecisioni.MOTIVI).contains("SPOLA_TURNO");
  }

  @Test
  void theFreeLoadOfAPort() {
    // troops only
    assertThat(Spola.caricoLibero(6, false, 10)).isEqualTo(6);
    // a home factory adds what it can place (2 per unit)
    assertThat(Spola.caricoLibero(6, true, 10)).isEqualTo(26);
    assertThat(Spola.caricoLibero(0, true, 0)).isZero();
    assertThat(Spola.valeIlViaggio(4, 4)).isTrue();
    assertThat(Spola.valeIlViaggio(2, 4)).isFalse();
  }

  /** 23/12: Central and Eastern United States share 101 Sea Zone, the troops are in Eastern. */
  @Test
  void theTroopsThatAreThereComeBeforeTheFactoryThatCouldProduce() {
    final Territory zone = data.getMap().getTerritoryOrNull("101 Sea Zone");
    final Spola.Porto central = porto("Central United States", zone, 24, 0);
    final List<Unit> transports =
        data.getUnitTypeList().getUnitTypeOrThrow("transport").create(3, player("Americans"));
    final int capacity = transports.get(0).getUnitAttachment().getTransportCapacity();
    final Spola.Porto eastern = porto("Eastern United States", zone, 40, 2 * capacity);
    final List<Spola.Coppia> pairs = new ArrayList<>();
    for (final Unit t : transports) {
      pairs.add(new Spola.Coppia(t, central, zone, 1));
      pairs.add(new Spola.Coppia(t, eastern, zone, 1));
    }
    final Map<Unit, Spola.Coppia> booked = Spola.prenota(pairs, List.of(central, eastern), 4);
    assertThat(booked).hasSize(3);
    // the troops fill two transports, only the third waits for the production
    assertThat(booked.values().stream().filter(c -> c.port() == eastern)).hasSize(2);
    assertThat(booked.values().stream().filter(c -> c.port() == central)).hasSize(1);
  }

  /** 23/12: a transport already in the zone counted twice and the shuttle of the turn was lost. */
  @Test
  void theTransportAlreadyInTheZoneDefendsOnce() {
    final Unit sample = ForzaSbarco.trasporti(data, player("Americans")).get(0);
    final Territory zone =
        data.getMap().getTerritories().stream()
            .filter(t -> t.getUnits().contains(sample))
            .findFirst()
            .orElseThrow();
    assertThat(Spola.difensori(player("Americans"), sample, zone))
        .contains(sample)
        .doesNotHaveDuplicates();
  }

  private Spola.Porto porto(
      final String name, final Territory zone, final int production, final int troops) {
    return new Spola.Porto(
        data.getMap().getTerritoryOrNull(name),
        new ArrayList<>(),
        List.of(zone),
        true,
        production,
        troops);
  }

  private GamePlayer player(final String n) {
    return data.getPlayerList().getPlayerId(n);
  }

  @Test
  void theStopAlongTheRoute() {
    // the farthest safe stop
    assertThat(Spola.tappa(new double[] {0, 10, 60, 20}, 40)).isEqualTo(3);
    assertThat(Spola.tappa(new double[] {0, 10, 60, 80}, 40)).isEqualTo(1);
    // no safe stop ahead, safe where it is: it stays
    assertThat(Spola.tappa(new double[] {30, 70, 90}, 40)).isZero();
    // nothing safe: the least risky (the farthest on ties)
    assertThat(Spola.tappa(new double[] {90, 70, 80}, 40)).isEqualTo(1);
    assertThat(Spola.tappa(new double[] {90, 70, 70}, 40)).isEqualTo(2);
  }
}
