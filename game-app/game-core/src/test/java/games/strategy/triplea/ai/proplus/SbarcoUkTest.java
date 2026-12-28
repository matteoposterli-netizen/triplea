package games.strategy.triplea.ai.proplus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.changefactory.ChangeFactory;
import games.strategy.triplea.ai.pro.AbstractProAi;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.proplus.strategia.llm.ProfiloStratega;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.OriginalOwnerTracker;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import games.strategy.triplea.odds.calculator.SeededBattleCalculator;
import games.strategy.triplea.settings.AbstractClientSettingTestCase;
import games.strategy.triplea.xml.TestMapGameData;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SBARCO UK: off by default, who waits, the choice of the beach, the landing on the real board. */
class SbarcoUkTest extends AbstractClientSettingTestCase {
  private static final long SEED = 20261225L;

  private final GameData data = TestMapGameData.GLOBAL1940.getGameData();
  private @TempDir Path profile;

  @BeforeEach
  void setUp() {
    System.setProperty(ProfiloStratega.FOLDER_PROPERTY, profile.toString());
    for (final String n : List.of("Americans", "British", "French", "Germans")) {
      Stratega.registra(data, player(n));
    }
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater() && !t.getOwner().isNull()) {
        data.performChange(OriginalOwnerTracker.addOriginalOwnerChange(t, t.getOwner()));
      }
    }
  }

  @AfterEach
  void tearDown() {
    System.clearProperty(ProfiloStratega.FOLDER_PROPERTY);
  }

  @Test
  void offByDefaultInNoBoxWithoutNamesInTheCode() throws Exception {
    assertThat(StrategaInterruttori.SBARCO_UK_R4.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).doesNotContain(StrategaInterruttori.SBARCO_UK_R4);
    round(4);
    assertThat(SbarcoUk.aspettaUsa(data, player("Americans"))).isFalse();
    assertThat(AereiSpiaggia.attiva(data, player("French"))).isFalse();
    assertThat(RegistroDecisioni.TIPI).contains(SbarcoUk.TIPO);
    assertThat(RegistroDecisioni.MOTIVI).contains("SBARCO_UK_ATTESA", "SBARCO_UK_ESEGUITO");
    assertThat(
            Files.readString(
                Path.of("src/main/java/games/strategy/triplea/ai/proplus/SbarcoUk.java"),
                StandardCharsets.UTF_8))
        .doesNotContain("Americans", "British\"", "French", "Germans", "London", "Normandy");
  }

  @Test
  void theUkPreparesBeforeRoundFourAndTheUsaWaitUntilRoundFive() {
    on("sbarco_uk_r4");
    round(3);
    assertThat(SpiaggiaComune.preparaInglesi(data, player("British"))).isTrue();
    round(4);
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isTrue();
    assertThat(SpiaggiaComune.aspettaUsa(data, player("British"))).isFalse();
    round(5);
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isFalse();
  }

  @Test
  void theBeachThatHoldsAndTheAllyReinforces() {
    final SbarcoUk.Config c = SbarcoUk.Config.get();
    final var rich = new SbarcoUk.Spiaggia("rich", 99, 80, 8, 8, 50);
    final var far = new SbarcoUk.Spiaggia("far", 99, 10, 8, 0, 40);
    final var near = new SbarcoUk.Spiaggia("near", 99, 45, 8, 8, 20);
    final var few = new SbarcoUk.Spiaggia("few", 99, 0, 3, 8, 90);
    assertThat(SbarcoUk.scegli(List.of(rich, far, near, few), 75, c)).contains(near);
    assertThat(SbarcoUk.scegli(List.of(rich, far, few), 75, c)).contains(far);
    assertThat(SbarcoUk.scegli(List.of(rich, few), 75, c)).isEmpty();
  }

  @Test
  void escortsOnlyAsNeededThenTransportsThenTroops() {
    final var costs =
        java.util.Map.of(
            "transport", 7, "infantry", 3, "artillery", 4, "armour", 6, "destroyer", 8);
    final var turns = SbarcoUk.Config.get().acquisti();
    assertThat(SbarcoUk.spesa(15, 1, 0, turns.get(1), costs))
        .isEqualTo(new SbarcoUk.Spesa(0, 0, 5));
    assertThat(SbarcoUk.spesa(26, 2, 0, turns.get(2), costs))
        .isEqualTo(new SbarcoUk.Spesa(0, 2, 3));
    // no threat: every PU in transports; a threat: the escort first
    assertThat(SbarcoUk.spesa(21, 3, 0, turns.get(3), costs))
        .isEqualTo(new SbarcoUk.Spesa(0, 3, 0));
    assertThat(SbarcoUk.spesa(22, 3, 1, turns.get(3), costs))
        .isEqualTo(new SbarcoUk.Spesa(1, 2, 0));
    // no escort is enough: neither escorts nor transports
    assertThat(SbarcoUk.spesa(21, 3, -1, turns.get(3), costs))
        .isEqualTo(new SbarcoUk.Spesa(0, 0, 6));
    assertThat(SbarcoUk.ordini(turns.get(3), new SbarcoUk.Spesa(1, 2, 0), "110 Sea Zone"))
        .hasSize(2)
        .allMatch(m -> "110 Sea Zone|United Kingdom".equals(m.factory()));
    // the round before, the overseas port instead of a home that does not hold
    assertThat(SbarcoUk.spesa(26, 1, -1, turns.get(2), costs))
        .isEqualTo(new SbarcoUk.Spesa(0, 3, 1));
    assertThat(SbarcoUk.ordini(turns.get(2), new SbarcoUk.Spesa(0, 3, 0), null))
        .allMatch(m -> "Quebec|United Kingdom".equals(m.factory()));
    assertThat(turns.values()).allMatch(t -> t.altrove().isEmpty());
    round(1);
    assertThat(SbarcoUk.turno(data, player("British"))).isEmpty();
    on("sbarco_uk_r4");
    assertThat(SbarcoUk.turno(data, player("British"))).isPresent();
    assertThat(SbarcoUk.turno(data, player("Americans"))).isEmpty();
  }

  @Test
  void theTransportsOnlyInTheSafePortAndTheRestInTroops() {
    final SbarcoUk.Turno t = SbarcoUk.Config.get().acquisti().get(2);
    final var out =
        SbarcoUk.soloAlSicuro(
            SbarcoUk.ordini(t, new SbarcoUk.Spesa(0, 3, 1), null), t, "Quebec", 9, false);
    assertThat(out).hasSize(2);
    assertThat(out.get(0).factory()).isEqualTo("Quebec|(only)");
    assertThat(out.get(0).minimum()).isEqualTo(3);
    assertThat(out.get(1).factory()).isEqualTo("United Kingdom");
    assertThat(out.get(1).minimum()).isEqualTo(9);
    assertThat(StrategaInterruttori.TRASPORTI_AL_SICURO.predefinito()).isFalse();
    assertThat(SbarcoUk.portoSicuro(data, player("British"))).isEmpty();
  }

  @Test
  void anEscortComesFirstOnlyWhenFewEnemyShipsCanArrive() {
    final SbarcoUk.Turno t = SbarcoUk.Config.get().acquisti().get(2);
    final var out =
        SbarcoUk.soloAlSicuro(
            SbarcoUk.ordini(t, new SbarcoUk.Spesa(0, 3, 1), null), t, "Quebec", 9, true);
    assertThat(out).hasSize(3);
    assertThat(out.get(0).unitTypes()).containsExactly("destroyer");
    assertThat(out.get(0).factory()).isEqualTo("Quebec|(only)");
    atWar();
    clearAxis();
    final GamePlayer uk = player("British");
    assertThat(SbarcoUk.scortaLontana(data, uk, "Quebec")).isFalse();
    final Territory z = territory("117 Sea Zone");
    data.performChange(ChangeFactory.addUnits(z, create("submarine", 1, player("Germans"))));
    assertThat(SbarcoUk.scortaLontana(data, uk, "Quebec")).isTrue();
    data.performChange(ChangeFactory.addUnits(z, create("submarine", 9, player("Germans"))));
    assertThat(SbarcoUk.scortaLontana(data, uk, "Quebec")).isFalse();
  }

  @Test
  void theEscortSailsWithTheTransports() {
    on("sbarco_insieme_r5,trasporti_al_sicuro");
    atWar();
    clearAxis();
    final GamePlayer uk = player("British");
    final Territory from = territory("121 Sea Zone");
    data.performChange(ChangeFactory.addUnits(from, create("transport", 2, uk)));
    data.performChange(ChangeFactory.addUnits(from, create("destroyer", 1, uk)));
    final ProData pro = proData(uk, 3);
    CoperturaUk.prepara(pro, calc());
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    CoperturaUk.viaggio(pro, calc(), del, Set.of());
    org.mockito.Mockito.verify(del, org.mockito.Mockito.atLeastOnce())
        .performMove(
            org.mockito.ArgumentMatchers.argThat(
                m ->
                    m.getRoute().getStart().equals(from)
                        && m.getUnits().stream()
                            .anyMatch(u -> u.getType().getName().equals("destroyer"))));
  }

  @Test
  void theJourneyHomeStopsWhereItIsSafestAndOneTurnFromThePort() {
    final Territory near = data.getMap().getTerritoryOrThrow("109 Sea Zone");
    final Territory half = data.getMap().getTerritoryOrThrow("123 Sea Zone");
    final Territory start = data.getMap().getTerritoryOrThrow("121 Sea Zone");
    final var a = new CoperturaUk.Tappa(near, 60, 1);
    final var b = new CoperturaUk.Tappa(half, 10, 2);
    final var c = new CoperturaUk.Tappa(start, 0, 4);
    assertThat(CoperturaUk.tappa(List.of(a, b, c), 2, 4)).contains(b);
    // never still, even where nothing is safe
    assertThat(CoperturaUk.tappa(List.of(a, c), 2, 4)).contains(a);
    assertThat(CoperturaUk.tappa(List.of(c), 2, 4)).isEmpty();
    // too far for next turn: nearer all the same
    assertThat(CoperturaUk.tappa(List.of(c), 2, 6)).contains(c);
  }

  @Test
  void loadedTransportsNeverSailIntoAGreaterRisk() {
    final var way = new CoperturaUk.Tappa(territory("123 Sea Zone"), 100, 2);
    final var back = new CoperturaUk.Tappa(territory("106 Sea Zone"), 0, 6);
    final var poor = new CoperturaUk.Tappa(territory("120 Sea Zone"), 60, 5);
    final var good = new CoperturaUk.Tappa(territory("117 Sea Zone"), 30, 2);
    // a safe stop on the way
    assertThat(CoperturaUk.sosta(List.of(way, back, good), 2, 4, 0, 40)).contains(good);
    // safe where they are
    assertThat(CoperturaUk.sosta(List.of(way, back), 2, 4, 20, 40)).isEmpty();
    // not safe: the safe zone, also farther from home
    assertThat(CoperturaUk.sosta(List.of(way, back, poor), 2, 4, 46, 40)).contains(back);
    // nothing safe: never a greater risk
    assertThat(CoperturaUk.sosta(List.of(way, poor), 2, 4, 46, 40)).isEmpty();
    assertThat(CoperturaUk.sosta(List.of(way, poor), 2, 4, 80, 40)).contains(poor);
    // lost anyway: at least toward home
    assertThat(CoperturaUk.sosta(List.of(way), 2, 4, 100, 40)).contains(way);
  }

  @Test
  void theTransportsBuiltOverseasLoadAndSailWithTheirCargo() {
    on("sbarco_insieme_r5,trasporti_al_sicuro");
    atWar();
    clearAxis();
    final GamePlayer uk = player("British");
    final Territory from = territory("121 Sea Zone");
    data.performChange(ChangeFactory.addUnits(from, create("transport", 2, uk)));
    data.performChange(ChangeFactory.addUnits(territory("Quebec"), create("infantry", 5, uk)));
    final ProData pro = proData(uk, 3);
    CoperturaUk.prepara(pro, calc());
    final List<games.strategy.engine.data.MoveDescription> moves = new java.util.ArrayList<>();
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any()))
        .thenAnswer(
            i -> {
              final games.strategy.engine.data.MoveDescription m = i.getArgument(0);
              moves.add(m);
              m.getUnitsToSeaTransports()
                  .forEach(
                      (u, tr) -> {
                        data.performChange(
                            ChangeFactory.moveUnits(
                                m.getRoute().getStart(), m.getRoute().getEnd(), List.of(u)));
                        data.performChange(
                            ChangeFactory.unitPropertyChange(
                                u, tr, Unit.PropertyName.TRANSPORTED_BY));
                      });
              return Optional.empty();
            });
    assertThat(CoperturaUk.caricaLontani(pro, calc(), del)).hasSizeGreaterThanOrEqualTo(4);
    final Set<Unit> kept = CoperturaUk.viaggio(pro, calc(), del, Set.of());
    // the map's own transport loads too
    assertThat(kept).filteredOn(Matches.unitIsLand()).hasSizeGreaterThanOrEqualTo(4);
    // the cargo sails with the transports
    assertThat(moves)
        .filteredOn(m -> m.getRoute().getStart().equals(from))
        .singleElement()
        .satisfies(m -> assertThat(m.getUnits()).hasSize(6));
  }

  @Test
  void theTroopsStayOnLandWhenTheTransportsHaveNoSafeZone() {
    on("sbarco_insieme_r5,trasporti_al_sicuro");
    atWar();
    clearAxis();
    final GamePlayer uk = player("British");
    final Territory from = territory("121 Sea Zone");
    data.performChange(ChangeFactory.addUnits(from, create("transport", 2, uk)));
    data.performChange(ChangeFactory.addUnits(territory("Quebec"), create("infantry", 5, uk)));
    for (final Territory z : data.getMap().getNeighbors(from, Matches.territoryIsWater())) {
      data.performChange(ChangeFactory.addUnits(z, create("battleship", 3, player("Germans"))));
    }
    final ProData pro = proData(uk, 3);
    CoperturaUk.prepara(pro, calc());
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    CoperturaUk.caricaLontani(pro, calc(), del);
    CoperturaUk.viaggio(pro, calc(), del, Set.of());
    org.mockito.Mockito.verify(del, org.mockito.Mockito.never())
        .performMove(
            org.mockito.ArgumentMatchers.argThat(
                m -> m.getRoute().getEnd().equals(from) && !m.getUnitsToSeaTransports().isEmpty()));
  }

  @Test
  void withTheWayHomeClosedTheConvoyGoesToTheAlliedFleet() {
    final var near = new CoperturaUk.Tappa(territory("106 Sea Zone"), 20, 5);
    final var risky = new CoperturaUk.Tappa(territory("104 Sea Zone"), 80, 3);
    assertThat(CoperturaUk.versoFlotta(List.of(near, risky), 8, 50)).contains(near);
    assertThat(CoperturaUk.versoFlotta(List.of(near, risky), 5, 50)).isEmpty();
    on("sbarco_insieme_r5,trasporti_al_sicuro");
    atWar();
    clearAxis();
    final GamePlayer uk = player("British");
    final GamePlayer usa = player("Americans");
    assertThat(CoperturaUk.flottaAlleata(data, uk)).isEmpty();
    final Territory fleet = territory("101 Sea Zone");
    final List<Unit> ships = create("transport", 2, usa);
    final List<Unit> men = create("infantry", 2, usa);
    data.performChange(ChangeFactory.addUnits(fleet, ships));
    data.performChange(ChangeFactory.addUnits(fleet, men));
    for (int i = 0; i < 2; i++) {
      data.performChange(
          ChangeFactory.unitPropertyChange(
              men.get(i), ships.get(i), Unit.PropertyName.TRANSPORTED_BY));
    }
    assertThat(CoperturaUk.flottaAlleata(data, uk)).contains(fleet);
    // empty transports count only when no ally has loaded ones
    data.performChange(
        ChangeFactory.addUnits(territory("91 Sea Zone"), create("transport", 5, usa)));
    assertThat(CoperturaUk.flottaAlleata(data, uk)).contains(fleet);
    assertThat(CoperturaUk.flottaAlleata(data, usa)).isEmpty();
  }

  @Test
  void onlyTheConvoyBornOverseasTakesItsCargoAlong() {
    on("sbarco_insieme_r5,trasporti_al_sicuro");
    atWar();
    clearAxis();
    final GamePlayer uk = player("British");
    final Territory from = territory("119 Sea Zone");
    final Unit ship = create("transport", 1, uk).get(0);
    final Unit man = create("infantry", 1, uk).get(0);
    data.performChange(ChangeFactory.addUnits(from, List.of(ship, man)));
    data.performChange(
        ChangeFactory.unitPropertyChange(man, ship, Unit.PropertyName.TRANSPORTED_BY));
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    assertThat(CoperturaUk.delConvoglio(ship)).isFalse();
    // as with the switch off: the engine refuses it and the ship stays with the other rules
    SbarcoConcentrato.muovi(data, uk, del, List.of(ship), territory("109 Sea Zone"));
    final var sent =
        org.mockito.ArgumentCaptor.forClass(games.strategy.engine.data.MoveDescription.class);
    verify(del).performMove(sent.capture());
    assertThat(sent.getValue().getUnits()).containsExactly(ship);
  }

  @Test
  void theTurnBeforeTheLandingTheConvoyWaitsWhereItReachesTheBeachesOfTheAlliedFleet() {
    final Territory dead = territory("116 Sea Zone");
    final Territory near = territory("108 Sea Zone");
    final Territory other = territory("118 Sea Zone");
    final Territory fleet = territory("104 Sea Zone");
    final var stay = new CoperturaUk.Tappa(dead, 0, 3);
    final var good = new CoperturaUk.Tappa(near, 10, 2);
    final var safer = new CoperturaUk.Tappa(other, 0, 3);
    final var joined = new CoperturaUk.Tappa(fleet, 20, 3);
    // the most beaches, then the fleet, then the least risk; never above the limit
    assertThat(CoperturaUk.pronta(List.of(stay, good, safer), Map.of(near, 3, other, 1), fleet, 40))
        .contains(good);
    assertThat(
            CoperturaUk.pronta(
                List.of(good, safer, joined), Map.of(near, 2, other, 2, fleet, 2), fleet, 40))
        .contains(joined);
    assertThat(CoperturaUk.pronta(List.of(good, safer), Map.of(near, 2, other, 2), fleet, 40))
        .contains(safer);
    assertThat(CoperturaUk.pronta(List.of(good), Map.of(near, 2), fleet, 5)).isEmpty();
    assertThat(CoperturaUk.pronta(List.of(stay), Map.of(near, 2), fleet, 40)).isEmpty();

    on("sbarco_insieme_r5,trasporti_al_sicuro");
    atWar();
    clearAxis();
    final GamePlayer uk = player("British");
    for (final String n : List.of("Normandy Bordeaux", "Holland Belgium")) {
      data.performChange(ChangeFactory.changeOwner(territory(n), player("Germans")));
    }
    final List<Unit> ships = create("transport", 2, uk);
    data.performChange(ChangeFactory.addUnits(dead, ships));
    final Territory far = territory("107 Sea Zone");
    // from 116 and 107 no beach is one turn away: the convoys that stopped there did not land
    assertThat(CoperturaUk.spiaggeComuni(data, uk, ships, Set.of(dead, far, near, other), fleet))
        .containsExactlyInAnyOrderEntriesOf(Map.of(near, 2, other, 2));
  }

  @Test
  void theyLoadAlsoWhenTheEnemyClosesTheWayHome() {
    on("sbarco_insieme_r5,trasporti_al_sicuro");
    atWar();
    clearAxis();
    final GamePlayer uk = player("British");
    final Territory from = territory("121 Sea Zone");
    data.performChange(ChangeFactory.addUnits(from, create("transport", 2, uk)));
    data.performChange(ChangeFactory.addUnits(territory("Quebec"), create("infantry", 5, uk)));
    final Set<Territory> ports = Set.of(territory("109 Sea Zone"), territory("110 Sea Zone"));
    for (final Territory p : ports) {
      for (final Territory z : data.getMap().getNeighbors(p, Matches.territoryIsWater())) {
        if (!ports.contains(z)) {
          data.performChange(ChangeFactory.addUnits(z, create("destroyer", 1, player("Germans"))));
        }
      }
    }
    final ProData pro = proData(uk, 3);
    CoperturaUk.prepara(pro, calc());
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    CoperturaUk.viaggio(pro, calc(), del, Set.of());
    org.mockito.Mockito.verify(del, org.mockito.Mockito.atLeast(4))
        .performMove(
            org.mockito.ArgumentMatchers.argThat(
                m -> m.getRoute().getEnd().equals(from) && !m.getUnitsToSeaTransports().isEmpty()));
  }

  @Test
  void onlyTheTroopsThatFillTheOverseasTransportsWaitThere() {
    on("sbarco_insieme_r5,trasporti_al_sicuro");
    atWar();
    final GamePlayer uk = player("British");
    for (final String n : List.of("Quebec", "Eastern United States", "Ontario")) {
      final Territory t = territory(n);
      data.performChange(
          ChangeFactory.removeUnits(
              t, List.copyOf(t.getMatches(Matches.unitIsOwnedBy(uk).and(Matches.unitIsLand())))));
    }
    data.performChange(
        ChangeFactory.addUnits(territory("Eastern United States"), create("infantry", 8, uk)));
    round(3);
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    // nothing built overseas: nobody leaves the ally's port
    assertThat(SbarcoUk.postiLontani(data, uk)).isZero();
    PonteAlleato.alPorto(data, uk, del);
    org.mockito.Mockito.verify(del, org.mockito.Mockito.never())
        .performMove(
            org.mockito.ArgumentMatchers.argThat(
                m -> m.getRoute().getStart().getName().equals("Eastern United States")));
    data.performChange(
        ChangeFactory.addUnits(territory("121 Sea Zone"), create("transport", 2, uk)));
    final int places = SbarcoUk.postiLontani(data, uk);
    assertThat(places).isBetween(5, 7);
    PonteAlleato.alPorto(data, uk, del);
    org.mockito.Mockito.verify(del, org.mockito.Mockito.atMost(places))
        .performMove(
            org.mockito.ArgumentMatchers.argThat(
                m -> m.getRoute().getStart().getName().equals("Eastern United States")));
    org.mockito.Mockito.verify(del, org.mockito.Mockito.atLeastOnce())
        .performMove(
            org.mockito.ArgumentMatchers.argThat(
                m -> m.getRoute().getStart().getName().equals("Eastern United States")));
  }

  @Test
  void thePortWithTheFewestEscortsThenTheSafest() {
    final var none = new CoperturaUk.Porto("none", -1, 100, 90);
    final var two = new CoperturaUk.Porto("two", 2, 80, 10);
    final var one = new CoperturaUk.Porto("one", 1, 60, 35);
    final var safer = new CoperturaUk.Porto("safer", 1, 60, 30);
    assertThat(CoperturaUk.scegli(List.of(none, two, one, safer))).contains(safer);
    assertThat(CoperturaUk.scegli(List.of(none))).isEmpty();
  }

  @Test
  void escortsAreBoughtOnlyAgainstAThreat() {
    on("sbarco_uk_r4,egitto_uk");
    atWar();
    clearAxis();
    final GamePlayer uk = player("British");
    data.performChange(
        ChangeFactory.addUnits(territory("110 Sea Zone"), create("transport", 4, uk)));
    CoperturaUk.prepara(proData(uk, 3), calc());
    assertThat(CoperturaUk.stato(data, uk)).get().extracting(CoperturaUk.Stato::navi).isEqualTo(0);
    // the other rounds have no estimate
    round(4);
    assertThat(CoperturaUk.stato(data, uk)).isEmpty();
    // too many planes for the escorts of a turn: no transports are bought
    data.performChange(
        ChangeFactory.addUnits(
            territory("Western Germany"), create("bomber", 30, player("Germans"))));
    CoperturaUk.prepara(proData(uk, 3), calc());
    assertThat(CoperturaUk.stato(data, uk)).get().extracting(CoperturaUk.Stato::navi).isEqualTo(-1);
    // the fighters stay anyway, the ships are free
    assertThat(CoperturaUk.tenute(data, uk)).allMatch(Matches.unitIsAir());
    assertThat(CoperturaUk.raduno(data, uk)).isEmpty();
  }

  @Test
  void shipsGatherInOnePortAndTheFightersStay() {
    on("sbarco_uk_r4");
    atWar();
    clearAxis();
    final GamePlayer uk = player("British");
    for (final String z : List.of("109 Sea Zone", "110 Sea Zone", "119 Sea Zone")) {
      data.performChange(ChangeFactory.addUnits(territory(z), create("transport", 1, uk)));
    }
    data.performChange(ChangeFactory.addUnits(territory("109 Sea Zone"), create("cruiser", 1, uk)));
    final ProData pro = proData(uk, 3);
    CoperturaUk.prepara(pro, calc());
    assertThat(CoperturaUk.tenute(data, uk))
        .anyMatch(Matches.unitIsAir())
        .anyMatch(Matches.unitIsSeaTransport());
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    assertThat(CoperturaUk.raduna(pro, calc(), del))
        .filteredOn(u -> u.getType().getName().equals("transport"))
        .hasSizeGreaterThanOrEqualTo(3);
  }

  @Test
  void theLandingIsOnlyInEurope() {
    on("sbarco_uk_r4");
    atWar();
    final GamePlayer ge = player("Germans");
    for (final String n : List.of("Morocco", "Normandy Bordeaux")) {
      data.performChange(ChangeFactory.changeOwner(territory(n), ge));
    }
    assertThat(SbarcoUk.spiagge(data)).contains("Normandy Bordeaux").doesNotContain("Morocco");
    assertThat(SbarcoUk.Config.get().escluse())
        .allMatch(n -> data.getMap().getTerritoryOrNull(n) != null);
  }

  @Test
  void togetherInRoundFiveWithOneMoreTurnOfTransports() {
    assertThat(StrategaInterruttori.SBARCO_INSIEME_R5.predefinito()).isFalse();
    assertThat(Stratega.ALLEATI_CONSIGLIATI).contains(StrategaInterruttori.SBARCO_INSIEME_R5);
    on("sbarco_insieme_r5");
    final GamePlayer uk = player("British");
    round(4);
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isTrue();
    assertThat(SbarcoUk.turno(data, uk)).get().extracting(SbarcoUk.Turno::trasporti).isEqualTo(6);
    round(5);
    assertThat(SpiaggiaComune.aspettaUsa(data, player("Americans"))).isFalse();
    assertThat(SbarcoUk.turno(data, uk)).isEmpty();
    assertThat(SbarcoInsieme.inTempo(4)).isFalse();
    assertThat(SbarcoInsieme.inTempo(6)).isTrue();
    assertThat(SbarcoInsieme.inTempo(7)).isFalse();
    // the UK does not land alone
    atWar();
    final IMoveDelegate del = mock(IMoveDelegate.class);
    assertThat(SbarcoUk.combattimento(proData(uk, 5), calc(), del, new SbarcoConcentrato.Stato()))
        .isEmpty();
  }

  @Test
  void theUsaLandOnlyWhereTheBeachHoldsWithTheUk() {
    on("sbarco_insieme_r5");
    atWar();
    clearAxis();
    final Territory beach = territory("Normandy Bordeaux");
    data.performChange(ChangeFactory.changeOwner(beach, player("Germans")));
    data.performChange(ChangeFactory.removeUnits(beach, List.copyOf(beach.getUnits())));
    final GamePlayer us = player("Americans");
    final List<Unit> cargo = create("infantry", 6, us);
    final var s = new SbarcoConcentrato.Stima(beach.getName(), List.of(), 6, 100, 12, 0, 0);
    final var africa = new SbarcoConcentrato.Stima("Morocco", List.of(), 6, 100, 12, 0, 0);
    final List<SbarcoConcentrato.Stima> est = new java.util.ArrayList<>(List.of(s, africa));
    new SbarcoInsieme(proData(us, 5), calc(), new SbarcoConcentrato.Stato())
        .filtra(est, t -> cargo);
    assertThat(est).containsExactly(s);
    data.performChange(
        ChangeFactory.addUnits(
            territory("Western Germany"), create("armour", 30, player("Germans"))));
    data.performChange(
        ChangeFactory.addUnits(
            territory("Holland Belgium"), create("armour", 30, player("Germans"))));
    data.performChange(ChangeFactory.changeOwner(territory("Holland Belgium"), player("Germans")));
    new SbarcoInsieme(proData(us, 5), calc(), new SbarcoConcentrato.Stato())
        .filtra(est, t -> cargo);
    assertThat(est).isEmpty();
  }

  private void clearAxis() {
    for (final Territory t : data.getMap().getTerritories()) {
      final List<Unit> us =
          List.copyOf(
              t.getMatches(u -> List.of("Germans", "Italians").contains(u.getOwner().getName())));
      if (!us.isEmpty()) {
        data.performChange(ChangeFactory.removeUnits(t, us));
      }
    }
  }

  @Test
  void onlyTheFrenchPlanesCountForTheBritishBeach() {
    on("sbarco_uk_r4");
    atWar();
    data.performChange(
        ChangeFactory.addUnits(
            territory("United Kingdom"),
            java.util.stream.Stream.of("French", "British", "Americans")
                .flatMap(n -> create("fighter", 2, player(n)).stream())
                .toList()));
    assertThat(
            AereiSpiaggia.previsti(
                proData(player("British"), 4), calc(), territory("Normandy Bordeaux")))
        .isNotEmpty()
        .allMatch(u -> u.isOwnedBy(player("French")));
  }

  @Test
  void theUkLandsWhereTheBeachHoldsAndWaitsWhereItDoesNot() {
    on("sbarco_uk_r4");
    atWar();
    final GamePlayer uk = player("British");
    final GamePlayer ge = player("Germans");
    for (final Territory t : data.getMap().getTerritories()) {
      for (final String n : List.of("Germans", "Italians")) {
        final List<Unit> us = List.copyOf(t.getMatches(Matches.unitIsOwnedBy(player(n))));
        if (!us.isEmpty()) {
          data.performChange(ChangeFactory.removeUnits(t, us));
        }
      }
    }
    final Territory beach = territory("Normandy Bordeaux");
    data.performChange(ChangeFactory.removeUnits(beach, List.copyOf(beach.getUnits())));
    data.performChange(ChangeFactory.changeOwner(beach, ge));
    data.performChange(
        ChangeFactory.addUnits(territory("United Kingdom"), create("infantry", 20, uk)));
    data.performChange(
        ChangeFactory.addUnits(territory("110 Sea Zone"), create("transport", 4, uk)));
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    final SbarcoConcentrato.Stato st = new SbarcoConcentrato.Stato();
    // before the round nothing
    assertThat(SbarcoUk.combattimento(proData(uk, 3), calc(), del, st)).isEmpty();
    final Set<Unit> moved = SbarcoUk.combattimento(proData(uk, 4), calc(), del, st);
    assertThat(moved).filteredOn(Matches.unitIsLand()).hasSizeGreaterThanOrEqualTo(4);
    assertThat(st.sbarchi).hasSize(1);
    // the landing is read as the ones of the USA: the preparation is over
    assertThat(SpiaggiaComune.preparaInglesi(data, uk)).isFalse();
  }

  @Test
  void theUkWaitsWhereNoBeachHolds() {
    on("sbarco_uk_r4");
    atWar();
    final GamePlayer uk = player("British");
    final GamePlayer ge = player("Germans");
    data.performChange(
        ChangeFactory.addUnits(territory("110 Sea Zone"), create("transport", 2, uk)));
    for (final String n : SbarcoUk.spiagge(data)) {
      data.performChange(ChangeFactory.addUnits(territory(n), create("infantry", 25, ge)));
    }
    final IMoveDelegate del = mock(IMoveDelegate.class);
    when(del.performMove(any())).thenReturn(Optional.empty());
    assertThat(SbarcoUk.combattimento(proData(uk, 4), calc(), del, new SbarcoConcentrato.Stato()))
        .isEmpty();
    assertThat(SpiaggiaComune.preparaInglesi(data, uk)).isTrue();
  }

  private List<Unit> create(final String type, final int n, final GamePlayer owner) {
    return data.getUnitTypeList().getUnitTypeOrThrow(type).create(n, owner);
  }

  private void on(final String switches) {
    StrategaInterruttori.accendi(data.getProperties(), "Allies", switches);
  }

  private void round(final int round) {
    data.getSequence().setRoundAndStep(round, "Purchase", player("British"));
  }

  private void atWar() {
    final var types = data.getRelationshipTypeList();
    final var tracker = data.getRelationshipTracker();
    for (final String a : List.of("Americans", "British", "French")) {
      for (final String e : List.of("Germans", "Italians")) {
        if (!player(a).isAtWar(player(e))) {
          data.performChange(
              ChangeFactory.relationshipChange(
                  player(a),
                  player(e),
                  tracker.getRelationshipType(player(a), player(e)),
                  types.getDefaultWarRelationship()));
        }
      }
      for (final String b : List.of("Americans", "British", "French")) {
        if (!a.equals(b) && !player(a).isAllied(player(b))) {
          data.performChange(
              ChangeFactory.relationshipChange(
                  player(a),
                  player(b),
                  tracker.getRelationshipType(player(a), player(b)),
                  types.getDefaultAlliedRelationship()));
        }
      }
    }
  }

  private GamePlayer player(final String name) {
    return data.getPlayerList().getPlayerId(name);
  }

  private Territory territory(final String name) {
    return data.getMap().getTerritoryOrThrow(name);
  }

  private ProData proData(final GamePlayer player, final int round) {
    data.getSequence().setRoundAndStep(round, "Purchase", player);
    final ProPlusTuning plus = new ProPlusTuning();
    final ProData proData = new ProData(false, plus);
    plus.attach(proData);
    proData.initializeSimulation(
        new TestAi(player.getName(), proData, new SeededBattleCalculator(SEED)), data, player);
    return proData;
  }

  private ProOddsCalculator calc() {
    final SeededBattleCalculator calculator = new SeededBattleCalculator(SEED);
    calculator.setGameData(data).join();
    return new ProOddsCalculator(calculator);
  }

  private static final class TestAi extends AbstractProAi {
    private final SeededBattleCalculator calculator;

    TestAi(final String name, final ProData proData, final SeededBattleCalculator calculator) {
      super(name, calculator, proData, ProPlusAi.PLAYER_LABEL);
      this.calculator = calculator;
    }

    @Override
    protected void prepareData(final GameData data) {
      calculator.setGameData(data).join();
    }
  }
}
