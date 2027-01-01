package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The fixed US force: off by default, only for the USA, and the pure rules of its purchase. */
class ForzaStabileTest extends AbstractClientSettingTestCase {
  private static final Map<String, Integer> COSTS =
      Map.of("carrier", 16, "destroyer", 8, "fighter", 10, "cruiser", 12);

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
  void inTheAlliesBoxAndOnlyForTheUsa() {
    final StrategaInterruttori s = StrategaInterruttori.FORZA_STABILE_USA;
    assertThat(s.predefinito()).isFalse();
    assertThat(StrategaInterruttori.of("forza_stabile_usa")).contains(s);
    // 24/12, Matteo: in the Allies box
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(s);
    assertThat(Stratega.ALLEATI_FORTI).contains(s);
    assertThat(Stratega.ASSE_CONSIGLIATO).doesNotContain(s);
    assertThat(ForzaStabile.attiva(data, player("Americans"))).isFalse();
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "forza_stabile_usa");
    assertThat(ForzaStabile.attiva(data, player("Americans"))).isTrue();
    assertThat(ForzaStabile.attiva(data, player("British"))).isFalse();
    assertThat(ForzaStabile.attiva(data, player("Germans"))).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains(ForzaStabile.TIPO);
    assertThat(RegistroDecisioni.MOTIVI)
        .contains("FORZA_STABILE_ACQUISTI", "FORZA_STABILE_SCORTA", "FORZA_STABILE_PRIMO_SBARCO");
  }

  @Test
  void theForceIsWorth64ThenHundred() {
    final ForzaStabile.Config c = ForzaStabile.Config.get();
    assertThat(pus(ForzaStabile.obiettivo(c, 1))).isEqualTo(64);
    assertThat(pus(ForzaStabile.obiettivo(c, 3))).isEqualTo(64);
    assertThat(pus(ForzaStabile.obiettivo(c, 4))).isEqualTo(100);
  }

  @Test
  void onlyTheMissingUnitsWithinTheTurnsLimit() {
    final Map<String, Integer> base = ForzaStabile.Config.get().base();
    final Map<String, Integer> start = Map.of("fighter", 1, "cruiser", 1);
    assertThat(ForzaStabile.daComprare(base, start, COSTS, 20)).containsExactly("carrier");
    assertThat(
            ForzaStabile.daComprare(
                base, Map.of("carrier", 1, "fighter", 1, "cruiser", 1), COSTS, 20))
        .containsExactly("destroyer", "destroyer");
    // the first one is bought even over the limit
    assertThat(ForzaStabile.daComprare(base, start, COSTS, 10)).containsExactly("carrier");
    // complete (or more than complete): nothing
    assertThat(
            ForzaStabile.daComprare(
                base, Map.of("carrier", 1, "destroyer", 3, "fighter", 2, "cruiser", 1), COSTS, 20))
        .isEmpty();
  }

  @Test
  void troopsAndTransportsTogether() {
    final List<Integer> troops = List.of(3, 4, 3, 6);
    // nothing on the coast, no ship: transport, 2 troops, transport, 2 troops...
    assertThat(ForzaStabile.coppie(30, 0, 0, 2, 7, troops))
        .isEqualTo(new ForzaStabile.Coppie(2, 4));
    // 4 places on the ships coming back: 4 troops first
    assertThat(ForzaStabile.coppie(16, 0, 4, 2, 7, troops))
        .isEqualTo(new ForzaStabile.Coppie(0, 4));
    // troops left on the coast: only ships
    assertThat(ForzaStabile.coppie(14, 7, 2, 2, 7, troops))
        .isEqualTo(new ForzaStabile.Coppie(2, 0));
  }

  @Test
  void aLandingRetakenAtOnceIsNotMadeButForACapital() {
    final ReteSbarchi.Esito node = ReteSbarchi.Esito.NODO;
    final ReteSbarchi.Esito stall = ReteSbarchi.Esito.PRESA_STALLO;
    final ReteSbarchi.Esito stable = ReteSbarchi.Esito.PRESA_STABILE;
    final ReteSbarchi.Esito no = ReteSbarchi.Esito.RIPRESA;
    assertThat(ReteSbarchi.ripresa(node, 87, 50, false)).isEqualTo(no);
    assertThat(ReteSbarchi.ripresa(stall, 51, 50, false)).isEqualTo(no);
    assertThat(ReteSbarchi.ripresa(node, 50, 50, false)).isEqualTo(node);
    assertThat(ReteSbarchi.ripresa(stall, 100, 50, true)).isEqualTo(stall);
    assertThat(ReteSbarchi.ripresa(stable, 100, 50, false)).isEqualTo(stable);
  }

  @Test
  void infantryAndArmourOnlyWithTheirLever() {
    final StrategaInterruttori s = StrategaInterruttori.FANTERIA_CARRI_USA;
    assertThat(s.predefinito()).isFalse();
    assertThat(StrategaInterruttori.TRASPORTI_RITORNO_USA.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI)
        .contains(
            s, StrategaInterruttori.PORTO_SICURO_USA, StrategaInterruttori.TRASPORTI_RITORNO_USA);
    final GamePlayer us = player("Americans");
    assertThat(troops(us)).contains("artillery");
    StrategaInterruttori.accendi(data.getProperties(), "Allies", "fanteria_carri_usa");
    assertThat(troops(us)).containsOnly("infantry", "armour");
  }

  private List<String> troops(final GamePlayer us) {
    return ForzaStabile.ordini(data, us).mix().get(0).unitTypes();
  }

  @Test
  void onlyTheTransportsThatArriveInTheirNextTurnCount() {
    final ForzaStabile.Config c = ForzaStabile.Config.get();
    final GamePlayer us = player("Americans");
    final var type = data.getUnitTypeList().getUnitTypeOrThrow("transport");
    final int before = ForzaStabile.trasportiVicini(data, us, c);
    final var map = data.getMap();
    final var port = map.getTerritoryOrThrow("101 Sea Zone");
    final var free = SbarcoConcentrato.libera(us);
    final var dist = SbarcoConcentrato.distanze(data, List.of(port), 5, free);
    final var near = dist.keySet().stream().filter(z -> dist.get(z) == 2).findFirst().orElseThrow();
    data.performChange(
        games.strategy.engine.data.changefactory.ChangeFactory.addUnits(near, type.create(2, us)));
    assertThat(ForzaStabile.trasportiVicini(data, us, c)).isEqualTo(before + 2);
    // far from every home port on both coasts: next to Europe
    data.performChange(
        games.strategy.engine.data.changefactory.ChangeFactory.addUnits(
            map.getTerritoryOrThrow("110 Sea Zone"), type.create(2, us)));
    // with trasporti_ritorno_usa those on their way home count too
    final int[] back = ForzaStabile.trasportiPerTurno(data, us, c);
    assertThat(back[0]).isEqualTo(before + 2);
    assertThat(back[2]).isGreaterThanOrEqualTo(before + 4);
    assertThat(ForzaStabile.trasportiVicini(data, us, c)).isEqualTo(before + 2);
  }

  @Test
  void enemyPlanesAtAnAirbaseScrambleAgainstALandingNextToIt() {
    final GamePlayer us = player("Americans");
    final GamePlayer de = player("Germans");
    data.performChange(
        games.strategy.engine.data.changefactory.ChangeFactory.relationshipChange(
            us,
            de,
            data.getRelationshipTracker().getRelationshipType(us, de),
            data.getRelationshipTypeList().getDefaultWarRelationship()));
    final var land = data.getMap().getTerritoryOrThrow("Western Germany");
    final var sea = data.getMap().getTerritoryOrThrow("112 Sea Zone");
    final var fighter = data.getUnitTypeList().getUnitTypeOrThrow("fighter");
    data.performChange(
        games.strategy.engine.data.changefactory.ChangeFactory.addUnits(
            land, fighter.create(5, de)));
    // the airbase's limit
    assertThat(SbarcoConcentrato.scrambleNemico(data, us, sea)).hasSize(3);
    // no airbase next to it, and never against the owner's own side
    assertThat(
            SbarcoConcentrato.scrambleNemico(
                data, us, data.getMap().getTerritoryOrThrow("104 Sea Zone")))
        .isEmpty();
    assertThat(SbarcoConcentrato.scrambleNemico(data, de, sea)).isEmpty();
  }

  @Test
  void aSubmarineNearTheHomePortIsAnsweredWithDestroyers() {
    assertThat(ForzaStabile.guardia(0, 3)).isZero();
    assertThat(ForzaStabile.guardia(1, 3)).isEqualTo(2);
    assertThat(ForzaStabile.guardia(9, 3)).isEqualTo(3);
    final GamePlayer us = player("Americans");
    final GamePlayer de = player("Germans");
    data.performChange(
        games.strategy.engine.data.changefactory.ChangeFactory.relationshipChange(
            us,
            de,
            data.getRelationshipTracker().getRelationshipType(us, de),
            data.getRelationshipTypeList().getDefaultWarRelationship()));
    final var port = data.getMap().getTerritoryOrThrow("101 Sea Zone");
    data.performChange(
        games.strategy.engine.data.changefactory.ChangeFactory.addUnits(
            port, data.getUnitTypeList().getUnitTypeOrThrow("submarine").create(1, de)));
    assertThat(ForzaStabile.guardiaServe(data, us)).isZero();
    StrategaInterruttori.accendi(
        data.getProperties(), "Allies", "forza_stabile_usa,porto_sicuro_usa");
    assertThat(ForzaStabile.guardiaServe(data, us)).isGreaterThanOrEqualTo(2);
    data.performChange(
        games.strategy.engine.data.changefactory.ChangeFactory.addUnits(
            port, data.getUnitTypeList().getUnitTypeOrThrow("destroyer").create(3, us)));
    final List<games.strategy.engine.data.Unit> guards = ForzaStabile.guardiaPorto(data, us);
    assertThat(guards).hasSizeGreaterThanOrEqualTo(2);
    // the port is occupied: they are free to attack, not held with the force
    assertThat(ForzaStabile.forza(data, us)).doesNotContainAnyElementsOf(guards);
  }

  @Test
  void theShipsCountInTheTurnTheyAreBack() {
    assertThat(ForzaStabile.turno(0, 2)).isEqualTo(1);
    assertThat(ForzaStabile.turno(2, 2)).isEqualTo(1);
    assertThat(ForzaStabile.turno(4, 2)).isEqualTo(2);
    assertThat(ForzaStabile.turno(5, 2)).isEqualTo(3);
    final List<Integer> troops = List.of(3, 6);
    // 4 places next turn, 40 the turn after: the troops wait one turn, no ship
    assertThat(ForzaStabile.coppie(27, 8, new int[] {4, 40, 40}, 8, 1, 2, 7, troops).trasporti())
        .isZero();
    // the troops bought meanwhile need places too: 8 + 2 turns of 8 against 20 places
    assertThat(ForzaStabile.coppie(27, 8, new int[] {4, 20, 20}, 8, 1, 2, 7, troops).trasporti())
        .isPositive();
  }

  @Test
  void theShipsOnlyForTheTroopsOfThisTurn() {
    // the real game, round 4: with the troops of the next turns many ships and hardly a troop
    final List<Integer> troops = List.of(3, 4);
    final var future = ForzaStabile.coppie(70, 0, new int[] {2, 2, 2}, 7, 1, 2, 7, troops);
    final var now = ForzaStabile.coppie(70, 0, new int[] {2, 2, 2}, 0, 1, 2, 7, troops);
    assertThat(now.trasporti()).isPositive().isLessThan(future.trasporti());
    assertThat(now.truppe()).isGreaterThan(future.truppe());
    // no troop is left without a place
    assertThat(now.trasporti() * 2 + 2).isGreaterThanOrEqualTo(now.truppe());
  }

  @Test
  void theTroopsThatExistHaveAPlaceNextTurn() {
    // round 5 of SP: 2 ships back next turn, 5 within two: 13 troops, half of them stayed home
    final List<Integer> troops = List.of(3, 6);
    final int[] back = {2, 5, 5};
    final int[] places = java.util.Arrays.stream(back).map(n -> n * 2).toArray();
    final var later = ForzaStabile.coppie(62, 5, places, 0, 1, 2, 7, troops);
    final var next = ForzaStabile.coppie(62, 5, places, 0, 0, 2, 7, troops);
    assertThat(next.trasporti()).isGreaterThan(later.trasporti());
    assertThat(next.trasporti() * 2 + places[0]).isGreaterThanOrEqualTo(5 + next.truppe());
    // the British that board the US ships are troops that exist: one ship more for two of them
    assertThat(ForzaStabile.coppie(62, 7, places, 0, 0, 2, 7, troops).trasporti())
        .isGreaterThanOrEqualTo(next.trasporti());
    assertThat(PonteAlleato.senzaNave(6, 1, 2)).isEqualTo(4);
    assertThat(PonteAlleato.senzaNave(2, 3, 2)).isZero();
  }

  @Test
  void theMainConvoyIsTheBiggest() {
    assertThat(ForzaStabile.principale(Map.of("a", 20.0, "b", 40.0))).contains("b");
    assertThat(ForzaStabile.principale(Map.of("b", 40.0, "a", 40.0))).contains("a");
    assertThat(ForzaStabile.principale(Map.of())).isEmpty();
  }

  @Test
  void theOrdersOfTheUsaAskOnlyForTheForceTransportsAndTroops() {
    final ProPurchaseOrders o = ForzaStabile.ordini(data, player("Americans"));
    assertThat(o.mix()).hasSize(1);
    assertThat(o.mix().get(0).name()).isEqualTo("truppe");
    assertThat(o.mandatory())
        .allMatch(
            m ->
                m.category().startsWith("forza_")
                    || m.category().equals("trasporti")
                    || m.category().startsWith("truppe_"));
    assertThat(o.mandatory()).noneMatch(m -> m.unitTypes().contains("bomber"));
  }

  private static int pus(final Map<String, Integer> force) {
    return force.entrySet().stream().mapToInt(e -> e.getValue() * COSTS.get(e.getKey())).sum();
  }

  private GamePlayer player(final String n) {
    return data.getPlayerList().getPlayerId(n);
  }
}
