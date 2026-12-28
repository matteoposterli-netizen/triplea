package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * SBARCO UK (25/12, Matteo): the transports that wait for the landing stay together in one port of
 * the home, with the warships near and under the fighters that scramble from it. Escorts are bought
 * only against a real threat: the fewest with which the enemy does not win there, else none and no
 * new transports either. Data in {@link SbarcoUk#RESOURCE}; nothing with that switch off.
 */
final class CoperturaUk {
  private CoperturaUk() {}

  /**
   * What the start of the turn shows, before the purchase is planned after a simulated turn: the
   * port (the safest one when none holds), whether it holds, the transports near, the escorts to
   * buy (-1: not even the most are enough).
   */
  record Stato(
      int round, @Nullable String zona, boolean regge, int trasporti, int navi, JsonObject riga) {
    /** The port the ships are built in: none when it does not hold. */
    @Nullable
    String cantiere() {
      return regge ? zona : null;
    }
  }

  private static final Map<String, Stato> INIZIO = new HashMap<>();

  /** A port with the escorts it needs and the enemy's win (%) without and with them. */
  record Porto(String zona, int navi, double senza, double con) {}

  /** The port (pure): the fewest escorts among those that hold, then the safest; else empty. */
  static Optional<Porto> scegli(final List<Porto> ports) {
    return ports.stream()
        .filter(p -> p.navi() >= 0)
        .min(
            java.util.Comparator.comparingInt(Porto::navi)
                .thenComparingDouble(Porto::con)
                .thenComparing(Porto::zona));
  }

  /** The turn's state; empty with the switch off, in the other rounds or without the estimate. */
  static Optional<Stato> stato(final GameState data, final GamePlayer player) {
    if (SbarcoUk.turno(data, player).isEmpty()) {
      return Optional.empty();
    }
    synchronized (INIZIO) {
      return Optional.ofNullable(INIZIO.get(player.getName()))
          .filter(s -> s.round() == data.getSequence().getRound());
    }
  }

  private static Set<Territory> porti(final GameState data) {
    return ForzaStabile.porti(data, List.of(SbarcoUk.Config.get().casa()));
  }

  /**
   * The own ships that can be in {@code z}: {@code start} with the movement of a whole turn, else
   * with what is left. A carrier with planes on it stays where it is.
   */
  private static Map<Unit, Territory> inPortata(
      final GameState data, final GamePlayer player, final Territory z, final boolean start) {
    final Map<Unit, Territory> out = new LinkedHashMap<>();
    SbarcoConcentrato.distanze(
            data, List.of(z), SbarcoUk.Config.get().passiMare(), SbarcoConcentrato.libera(player))
        .forEach(
            (t, d) -> {
              final boolean planes =
                  t.anyUnitsMatch(Matches.unitIsOwnedBy(player).and(Matches.unitIsAir()));
              for (final Unit u :
                  t.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsSea()))) {
                final int moves =
                    start ? Portata.movimento(data, u, t) : u.getMovementLeft().intValue();
                if (d == 0
                    || (d <= moves
                        && u.getUnloaded().isEmpty()
                        && !(planes && Matches.unitIsCarrier().test(u)))) {
                  out.put(u, t);
                }
              }
            });
    return out;
  }

  /** The defenders of {@code z}: {@code ships}, the allies there, the planes that scramble. */
  private static List<Unit> difensori(
      final GameState data,
      final GamePlayer player,
      final Territory z,
      final java.util.Collection<Unit> ships) {
    final Set<Unit> out = new LinkedHashSet<>(ships);
    out.addAll(
        z.getMatches(
            Matches.isUnitAllied(player).and(Matches.unitIsSea().or(Matches.unitIsAir()))));
    out.addAll(AlleatiR5.scramble(data, player, z));
    return List.copyOf(out);
  }

  private static double rischio(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory z,
      final List<Unit> att,
      final List<Unit> def) {
    if (att.isEmpty()) {
      return 0;
    }
    return def.isEmpty()
        ? 100
        : calc.calculateBattleResults(proData, z, att, def, List.of()).getWinPercentage();
  }

  private static ProTerritoryManager minacce(
      final ProData proData, final ProOddsCalculator calc, final Set<Territory> zones) {
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(zones, zones);
    return tm;
  }

  /** The enemy ships and planes that reach {@code z}: the troops on board do not fight there. */
  private static List<Unit> minaccia(
      final ProTerritoryManager tm, final Territory z, final Set<GamePlayer> enemies) {
    return ForzaSbarco.minaccia(tm, z, enemies).stream()
        .filter(Matches.unitIsSea().or(Matches.unitIsAir()))
        .toList();
  }

  /** The port where the ships gather this turn; empty with the switch off. */
  static Optional<Territory> raduno(final GameState data, final GamePlayer player) {
    return stato(data, player)
        .map(Stato::cantiere)
        .map(n -> data.getMap().getTerritoryOrNull(n))
        .filter(SbarcoConcentrato.libera(player));
  }

  private static Set<GamePlayer> nemici(final GameState data, final GamePlayer player) {
    final Set<GamePlayer> out = new LinkedHashSet<>();
    data.getPlayerList().getPlayers().stream().filter(player::isAtWar).forEach(out::add);
    return out;
  }

  /** Before the purchase, on the real game: the port and the escorts it needs. Never throws. */
  static void prepara(final ProData proData, final ProOddsCalculator calc) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    synchronized (INIZIO) {
      INIZIO.remove(player.getName());
    }
    final Optional<SbarcoUk.Turno> turn = SbarcoUk.turno(data, player);
    if (turn.isEmpty()) {
      return;
    }
    try {
      final SbarcoUk.Config c = SbarcoUk.Config.get();
      final int near = SpiaggiaComune.vicini(data, player);
      final Map<String, Integer> costs = Impegno.costiAcquisto(data, player);
      final int free =
          player.getResources().getQuantity("PUs")
              - EgittoUk.spesa(EgittoUk.ordini(data, player), costs);
      // BOMBARDIERI PRESTO: bought first (switch off: nothing)
      final int pus =
          free
              - BombardieriSempre.spesa(BombardieriPresto.ordine(data, player, costs, free), costs);
      final int cost = costs.getOrDefault(c.nave(), 0);
      final int max = cost <= 0 ? 0 : Math.max(0, Math.min(turn.get().naviMassime(), pus / cost));
      final List<Unit> extra =
          max == 0
              ? List.of()
              : data.getUnitTypeList().getUnitTypeOrThrow(c.nave()).createTemp(max, player);
      final Set<Territory> zones = new LinkedHashSet<>(porti(data));
      zones.removeIf(SbarcoConcentrato.libera(player).negate());
      final ProTerritoryManager tm = minacce(proData, calc, zones);
      final Set<GamePlayer> enemies = nemici(data, player);
      final List<Porto> ports = new ArrayList<>();
      final JsonObject rows = new JsonObject();
      for (final Territory z : zones) {
        final List<Unit> att = minaccia(tm, z, enemies);
        final List<Unit> def =
            difensori(data, player, z, inPortata(data, player, z, true).keySet());
        final Map<Integer, Double> known = new HashMap<>();
        final java.util.function.IntToDoubleFunction risk =
            n ->
                known.computeIfAbsent(
                    n,
                    k -> {
                      final List<Unit> all = new ArrayList<>(def);
                      all.addAll(extra.subList(0, k));
                      return rischio(proData, calc, z, att, all);
                    });
        final int n = TieniTesta.minimo(max, risk, c.sogliaRischio());
        final Porto p =
            new Porto(z.getName(), n, risk.applyAsDouble(0), risk.applyAsDouble(n < 0 ? max : n));
        ports.add(p);
        final JsonObject o = new JsonObject();
        o.add("minaccia", TrasportiProtetti.perTipo(att));
        o.add("difesa", TrasportiProtetti.perTipo(def));
        o.addProperty("rischio_pct", AlleatiR5.round1(p.senza()));
        o.addProperty("navi_necessarie", n);
        o.addProperty("rischio_con_navi_pct", AlleatiR5.round1(p.con()));
        rows.add(z.getName(), o);
      }
      final Optional<Porto> best = scegli(ports);
      // nothing worth an escort: no ship, whatever the threat
      final boolean worth = Math.max(near, turn.get().trasporti()) >= c.trasportiDaCoprire();
      final int ships =
          best.isEmpty() && turn.get().trasporti() > 0
              ? -1
              : !worth ? 0 : best.map(Porto::navi).orElse(-1);
      final String port =
          best.map(Porto::zona)
              .orElseGet(
                  () ->
                      ports.stream()
                          .min(java.util.Comparator.comparingDouble(Porto::con))
                          .map(Porto::zona)
                          .orElse(null));
      final JsonObject row = new JsonObject();
      row.addProperty("raduno", best.map(Porto::zona).orElse("nessuno"));
      row.addProperty("navi_di_copertura", ships);
      row.add("porti", rows);
      synchronized (INIZIO) {
        INIZIO.put(
            player.getName(),
            new Stato(data.getSequence().getRound(), port, best.isPresent(), near, ships, row));
      }
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] SBARCO UK, copertura: " + e);
    }
  }

  /**
   * The combat move: the warships that can gather and the planes that scramble stay out of Hard's
   * attacks. The warships are free while an enemy ship is in a port of the home.
   */
  static Set<Unit> tenute(final GameState data, final GamePlayer player) {
    final Set<Unit> out = new LinkedHashSet<>();
    final Territory z =
        stato(data, player)
            .map(Stato::zona)
            .map(n -> data.getMap().getTerritoryOrNull(n))
            .orElse(null);
    if (z == null) {
      return out;
    }
    AlleatiR5.scramble(data, player, z).stream().filter(u -> u.isOwnedBy(player)).forEach(out::add);
    if (stato(data, player).filter(Stato::regge).isPresent()
        && porti(data).stream().allMatch(SbarcoConcentrato.libera(player))) {
      out.addAll(inPortata(data, player, z, false).keySet());
    }
    return out;
  }

  /** A stop of the journey home: the enemy's odds there and the zones left to the port. */
  record Tappa(Territory zona, double rischio, int passi) {}

  /**
   * The stop (pure): among those from which the port is reached next turn the least risky one, the
   * nearest to home if alike; with none, among all of them, but only the ones nearer than now.
   */
  static Optional<Tappa> tappa(final List<Tappa> all, final int movimento, final int adesso) {
    final java.util.Comparator<Tappa> order =
        java.util.Comparator.comparingDouble(Tappa::rischio)
            .thenComparingInt(Tappa::passi)
            .thenComparing(x -> x.zona().getName());
    final Optional<Tappa> next =
        all.stream().filter(x -> x.passi() <= movimento && x.passi() < adesso).min(order);
    return next.isPresent() ? next : all.stream().filter(x -> x.passi() < adesso).min(order);
  }

  /**
   * Where the loaded transports go (pure): the stop on the way if it is safe; else they wait where
   * they are, if safe; else the least risky zone in reach that is safe, also away from home; with
   * nothing safe the stop on the way, but never for a greater risk than staying. Empty: they stay.
   */
  static Optional<Tappa> sosta(
      final List<Tappa> all,
      final int movimento,
      final int adesso,
      final double fermi,
      final double soglia) {
    final Optional<Tappa> way = tappa(all, movimento, adesso);
    if (way.filter(x -> x.rischio() <= soglia).isPresent()) {
      return way;
    }
    if (fermi <= soglia) {
      return Optional.empty();
    }
    final Optional<Tappa> safest =
        all.stream()
            .filter(x -> x.rischio() < fermi)
            .min(
                java.util.Comparator.comparingDouble(Tappa::rischio)
                    .thenComparingInt(Tappa::passi)
                    .thenComparing(x -> x.zona().getName()));
    if (safest.filter(x -> x.rischio() <= soglia).isPresent()) {
      return safest;
    }
    return way.filter(x -> x.rischio() <= fermi).or(() -> safest);
  }

  /**
   * TRASPORTI AL SICURO (27/12, Matteo), the non-combat move: the transports too far to be home
   * this turn (built in the overseas port) load the troops next to them and start at once, all to
   * the same stop. Measured before (3 PC games): they waited there without cargo or escort, and in
   * two games out of two one submarine sank all three. {@code done}: units already used. Returns
   * the units it keeps; empty with the switch off. Never throws.
   */
  static Set<Unit> viaggio(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Set<Unit> done) {
    final Set<Unit> out = new LinkedHashSet<>();
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!SbarcoUk.alSicuro(data, player)) {
      return out;
    }
    final Optional<Territory> home =
        stato(data, player).map(Stato::zona).map(n -> data.getMap().getTerritoryOrNull(n));
    if (home.isEmpty()) {
      return out;
    }
    try {
      final java.util.function.Predicate<Territory> free = SbarcoConcentrato.libera(player);
      // two turns of sailing with a transport's movement of two
      final Map<Territory, Integer> steps =
          // enemy ships around home close the way, not the loading and the first half
          SbarcoConcentrato.distanze(data, List.of(home.get()), MASSIMO_VIAGGIO, z -> true);
      // only those of the overseas port, on the first half of the way
      final Set<Territory> region =
          SbarcoConcentrato.distanze(
                  data, ForzaStabile.porti(data, SbarcoUk.portiLontani()), PRIMA_META, free)
              .keySet();
      for (final Territory from : List.copyOf(steps.keySet())) {
        final List<Unit> ships =
            from
                .getMatches(
                    Matches.unitIsOwnedBy(player)
                        .and(Matches.unitIsSeaTransportButNotCombatSeaTransport()))
                .stream()
                .filter(u -> !done.contains(u) && !out.contains(u) && u.getUnloaded().isEmpty())
                // or already sailing with the ally's fleet
                .filter(u -> region.contains(from) || CON_LA_FLOTTA.contains(u.getId().toString()))
                .toList();
        if (ships.isEmpty()) {
          continue;
        }
        // the escort built with them
        final List<Unit> escort =
            scorte(player, from).stream()
                .filter(u -> !done.contains(u) && !out.contains(u))
                .toList();
        final List<Unit> group = new ArrayList<>(ships);
        group.addAll(escort);
        final int moves =
            ships.stream().mapToInt(u -> u.getMovementLeft().intValue()).min().orElse(0);
        if (moves <= 0 || steps.get(from) <= moves) {
          continue;
        }
        ships.forEach(u -> CONVOGLIO.add(u.getId().toString()));
        if (salvi(proData, calc, from, ships)) {
          carica(data, player, del, ships, from, out);
        }
        final int loaded = ships.stream().mapToInt(u -> u.getTransporting(from).size()).sum();
        final Map<Territory, Integer> reach =
            SbarcoConcentrato.distanze(data, List.of(from), moves, free);
        final Set<Territory> zones = new LinkedHashSet<>(reach.keySet());
        zones.removeIf(z -> !free.test(z));
        final Map<Territory, Double> risk =
            Spola.rischi(proData, calc, zones, escort.isEmpty() ? List.of() : group);
        final List<Tappa> all =
            zones.stream()
                .filter(steps::containsKey)
                .map(z -> new Tappa(z, risk.getOrDefault(z, 100.0), steps.get(z)))
                .toList();
        final double still = risk.getOrDefault(from, 100.0);
        final double limit = soglia(escort);
        final Optional<Tappa> alone = sosta(all, moves, steps.get(from), still, limit);
        // 28/12: in 30 games out of 62 they waited overseas until round 4: if they cannot be one
        // turn from home they go to the ally's fleet, which has its escort and lands in round 5
        final Optional<Territory> ally =
            loaded > 0 ? flottaAlleata(data, player) : Optional.empty();
        // 28/12: the turn before the landing home is too far to land with the ally: a zone from
        // which the beaches of its fleet are one turn away comes first
        final Map<Territory, Integer> beaches =
            ally.isPresent() && data.getSequence().getRound() >= SbarcoInsieme.round() - 1
                ? spiaggeComuni(data, player, ships, zones, ally.get())
                : Map.of();
        final Optional<Tappa> ready =
            pronta(
                zones.stream()
                    .filter(steps::containsKey)
                    .map(z -> new Tappa(z, risk.getOrDefault(z, 100.0), steps.get(z)))
                    .toList(),
                beaches,
                ally.orElse(null),
                limit);
        final Optional<Territory> fleet =
            ready.isPresent() || alone.filter(x -> x.passi() <= moves).isEmpty()
                ? ally
                : Optional.empty();
        final Map<Territory, Integer> toFleet =
            fleet
                .map(z -> SbarcoConcentrato.distanze(data, List.of(z), MASSIMO_VIAGGIO, free))
                .orElse(Map.of());
        final Optional<Tappa> joined =
            versoFlotta(
                zones.stream()
                    .filter(z -> toFleet.containsKey(z) && steps.containsKey(z))
                    .map(
                        z ->
                            new Tappa(
                                z, risk.getOrDefault(z, 100.0), toFleet.get(z) + steps.get(z)))
                    .toList(),
                toFleet.containsKey(from) ? toFleet.get(from) + steps.get(from) : Integer.MAX_VALUE,
                limit);
        final Optional<Tappa> to =
            ready.isPresent()
                ? ready.filter(x -> !x.zona().equals(from))
                : joined
                    .map(x -> new Tappa(x.zona(), x.rischio(), steps.get(x.zona())))
                    .or(() -> alone);
        if (ready.isPresent() || joined.isPresent() || fleet.filter(from::equals).isPresent()) {
          ships.forEach(u -> CON_LA_FLOTTA.add(u.getId().toString()));
        }
        final List<Unit> moved =
            to.isEmpty()
                ? List.of()
                : SbarcoConcentrato.muovi(data, player, del, group, to.get().zona());
        if (!moved.isEmpty() || loaded > 0) {
          for (final Unit tr : group) {
            out.add(tr);
            out.addAll(tr.getTransporting());
          }
        }
        final JsonObject row = new JsonObject();
        row.addProperty("da", from.getName());
        row.addProperty("verso", home.get().getName());
        row.addProperty("trasporti", ships.size());
        row.addProperty("scorte", escort.size());
        row.addProperty("movimento", moves);
        row.addProperty("unita_caricate", loaded);
        row.addProperty("mossi", moved.size());
        row.addProperty("rischio_da_fermi_pct", AlleatiR5.round1(still));
        fleet.ifPresent(
            z -> {
              row.addProperty("flotta_alleata", z.getName());
              row.addProperty("verso_la_flotta", ready.isPresent() || joined.isPresent());
              row.addProperty("a_un_turno_dalle_spiagge", ready.isPresent());
              row.addProperty("passi_dalla_flotta", toFleet.getOrDefault(from, -1));
              final JsonObject seen = new JsonObject();
              zones.forEach(
                  x -> {
                    final JsonObject o = new JsonObject();
                    o.addProperty("rischio_pct", AlleatiR5.round1(risk.getOrDefault(x, 100.0)));
                    o.addProperty("passi_flotta", toFleet.getOrDefault(x, -1));
                    o.addProperty("passi_casa", steps.getOrDefault(x, -1));
                    o.addProperty("spiagge", beaches.getOrDefault(x, 0));
                    seen.add(x.getName(), o);
                  });
              row.add("zone_viste", seen);
            });
        to.ifPresent(
            x -> {
              row.addProperty("tappa", x.zona().getName());
              row.addProperty("rischio_pct", AlleatiR5.round1(x.rischio()));
              row.addProperty("passi_da_casa", x.passi());
            });
        IndicazioniP6.registra(
            data,
            player,
            SbarcoUk.TIPO,
            "TRASPORTI_VIAGGIO",
            "i trasporti nati lontano caricano e partono subito verso casa",
            row);
      }
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] TRASPORTI AL SICURO, viaggio: " + e);
    }
    return out;
  }

  private static final int PRIMA_META = 2;

  /** The transports (ids) born overseas that loaded there or sailed from there. */
  private static final Set<String> CONVOGLIO = java.util.concurrent.ConcurrentHashMap.newKeySet();

  /** Whether {@code u} is a transport of the convoy from the overseas port. */
  static boolean delConvoglio(final Unit u) {
    return CONVOGLIO.contains(u.getId().toString());
  }

  /** The transports (ids) that left for the ally's fleet. */
  private static final Set<String> CON_LA_FLOTTA =
      java.util.concurrent.ConcurrentHashMap.newKeySet();

  /**
   * The zone with the most loaded transports of an ally (two at least; ties: the most ships, then
   * the name); before they load, the zone with the most transports.
   */
  static Optional<Territory> flottaAlleata(final GameState data, final GamePlayer player) {
    return flottaAlleata(data, player, true).or(() -> flottaAlleata(data, player, false));
  }

  private static Optional<Territory> flottaAlleata(
      final GameState data, final GamePlayer player, final boolean onlyLoaded) {
    final java.util.function.Predicate<Unit> allied =
        u -> !u.isOwnedBy(player) && player.isAllied(u.getOwner()) && Matches.unitIsSea().test(u);
    final java.util.function.ToIntFunction<Territory> cargo =
        z ->
            (int)
                z.getUnits().stream()
                    .filter(allied)
                    .filter(Matches.unitIsSeaTransportButNotCombatSeaTransport())
                    .filter(u -> !onlyLoaded || u.isTransporting())
                    .count();
    return data.getMap().getTerritories().stream()
        .filter(Territory::isWater)
        .filter(z -> cargo.applyAsInt(z) >= 2)
        .min(
            java.util.Comparator.<Territory>comparingInt(z -> -cargo.applyAsInt(z))
                .thenComparingLong(z -> -z.getUnits().stream().filter(allied).count())
                .thenComparing(Territory::getName));
  }

  /**
   * For each of {@code zones}, how many enemy beaches of the joint landing both the transports from
   * there and the ally's fleet (from {@code flotta}) reach next turn; the zones with none are left
   * out.
   */
  static Map<Territory, Integer> spiaggeComuni(
      final GameState data,
      final GamePlayer player,
      final List<Unit> transports,
      final Set<Territory> zones,
      final Territory flotta) {
    final SbarcoUk.Config c = SbarcoUk.Config.get();
    final java.util.function.Predicate<Territory> free = SbarcoConcentrato.libera(player);
    final Set<Territory> reachable = spiagge(data, player, flotta, c.passiMare(), free);
    reachable.removeIf(t -> c.escluse().contains(t.getName()));
    final Map<Territory, Integer> out = new LinkedHashMap<>();
    for (final Territory z : zones) {
      final int moves =
          transports.stream().mapToInt(u -> Portata.movimento(data, u, z)).min().orElse(0);
      final Set<Territory> own = spiagge(data, player, z, moves, free);
      own.retainAll(reachable);
      if (!own.isEmpty()) {
        out.put(z, own.size());
      }
    }
    return out;
  }

  /** The enemy coasts next to a zone within {@code moves} of {@code from}. */
  private static Set<Territory> spiagge(
      final GameState data,
      final GamePlayer player,
      final Territory from,
      final int moves,
      final java.util.function.Predicate<Territory> free) {
    final Set<Territory> out = new LinkedHashSet<>();
    SbarcoConcentrato.distanze(data, List.of(from), moves, free).keySet().stream()
        .filter(free)
        .forEach(z -> out.addAll(data.getMap().getNeighbors(z, Matches.territoryIsLand())));
    out.removeIf(t -> !player.isAtWar(t.getOwner()));
    return out;
  }

  /**
   * Where the convoy waits for the landing of the next turn (pure): among the safe zones with
   * beaches in common ({@code spiagge}) the one with the most, then the ally's fleet, then the
   * least risky. It can be the zone where the convoy already is. Empty: no such zone.
   */
  static Optional<Tappa> pronta(
      final List<Tappa> all,
      final Map<Territory, Integer> spiagge,
      @Nullable final Territory flotta,
      final double soglia) {
    return all.stream()
        .filter(x -> x.rischio() <= soglia && spiagge.getOrDefault(x.zona(), 0) > 0)
        .min(
            java.util.Comparator.<Tappa>comparingInt(x -> -spiagge.get(x.zona()))
                .thenComparing(x -> !x.zona().equals(flotta))
                .thenComparingDouble(Tappa::rischio)
                .thenComparing(x -> x.zona().getName()));
  }

  /**
   * The stop towards the ally's fleet (pure; {@code passi} = zones to the fleet + zones to home):
   * the nearest one, then the least risky, only if safe and nearer than now ({@code adesso}).
   */
  static Optional<Tappa> versoFlotta(final List<Tappa> all, final int adesso, final double soglia) {
    return all.stream()
        .filter(x -> x.rischio() <= soglia && x.passi() < adesso)
        .min(
            java.util.Comparator.comparingInt(Tappa::passi)
                .thenComparingDouble(Tappa::rischio)
                .thenComparing(x -> x.zona().getName()));
  }

  /**
   * TRASPORTI AL SICURO: the empty transports next to the overseas port load the troops there, also
   * when home is one turn away and {@link #raduna} takes them. One alone is the map's own. Returns
   * the units loaded; nothing with the switch off. Never throws.
   */
  static Set<Unit> caricaLontani(
      final ProData proData, final ProOddsCalculator calc, final IMoveDelegate del) {
    final Set<Unit> used = new LinkedHashSet<>();
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!SbarcoUk.alSicuro(data, player) || stato(data, player).isEmpty()) {
      return used;
    }
    try {
      final Map<Territory, List<Unit>> empty = new LinkedHashMap<>();
      int n = 0;
      for (final Territory z : ForzaStabile.porti(data, SbarcoUk.portiLontani())) {
        final List<Unit> ships =
            z
                .getMatches(
                    Matches.unitIsOwnedBy(player)
                        .and(Matches.unitIsSeaTransportButNotCombatSeaTransport()))
                .stream()
                .filter(
                    u ->
                        !u.isTransporting(z)
                            && u.getUnloaded().isEmpty()
                            && u.getMovementLeft().signum() > 0)
                .toList();
        n += ships.size();
        empty.put(z, ships);
      }
      if (n > 1) {
        empty.forEach(
            (z, ships) -> {
              if (!ships.isEmpty() && salvi(proData, calc, z, ships)) {
                ships.forEach(u -> CONVOGLIO.add(u.getId().toString()));
                carica(data, player, del, ships, z, used);
              }
            });
      }
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] TRASPORTI AL SICURO, carico: " + e);
    }
    return used;
  }

  /**
   * Whether loaded transports in {@code from} have a safe zone to end the turn: there, in reach, or
   * in the home port when it holds with the whole fleet. Otherwise the troops stay on land.
   */
  private static boolean salvi(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory from,
      final List<Unit> ships) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final int moves = ships.stream().mapToInt(u -> u.getMovementLeft().intValue()).min().orElse(0);
    final Set<Territory> zones =
        SbarcoConcentrato.distanze(data, List.of(from), moves, SbarcoConcentrato.libera(player))
            .keySet();
    final Optional<Stato> home = stato(data, player).filter(Stato::regge);
    if (home.isPresent() && zones.stream().anyMatch(z -> z.getName().equals(home.get().zona()))) {
      return true;
    }
    final List<Unit> escort = scorte(player, from);
    final List<Unit> group = new ArrayList<>(ships);
    group.addAll(escort);
    final double limit = soglia(escort);
    return Spola.rischi(proData, calc, zones, escort.isEmpty() ? List.of() : group)
        .values()
        .stream()
        .anyMatch(r -> r <= limit);
  }

  /** The own escorts in {@code z}. */
  private static List<Unit> scorte(final GamePlayer player, final Territory z) {
    return z
        .getMatches(
            Matches.unitIsOwnedBy(player)
                .and(u -> u.getType().getName().equals(SbarcoUk.Config.get().nave())))
        .stream()
        .toList();
  }

  /** The risk the loaded transports accept, alone or with an escort. */
  private static double soglia(final List<Unit> escort) {
    final SbarcoUk.Config c = SbarcoUk.Config.get();
    return escort.isEmpty() ? c.sogliaRischio() : c.sogliaScortati();
  }

  /** The farthest a transport starts from: four turns of sailing. */
  private static final int MASSIMO_VIAGGIO = 8;

  /**
   * The empty ones of {@code ships} load the own troops on the land next to {@code from}, the most
   * expensive first; one unit stays in each territory. Returns the units loaded.
   */
  private static int carica(
      final GameData data,
      final GamePlayer player,
      final IMoveDelegate del,
      final List<Unit> ships,
      final Territory from,
      final Set<Unit> used) {
    int loaded = 0;
    for (final Unit tr : ships) {
      if (tr.isTransporting()) {
        continue;
      }
      int room = tr.getUnitAttachment().getTransportCapacity();
      for (final Territory land : data.getMap().getNeighbors(from, Matches.territoryIsLand())) {
        final List<Unit> troops = new ArrayList<>();
        for (final Unit u : land.getMatches(Matches.unitIsOwnedBy(player))) {
          if (ReteSbarchi.combattente(u)
              && !used.contains(u)
              && u.getMovementLeft().signum() > 0
              && u.getUnitAttachment().getTransportCost() > 0) {
            troops.add(u);
          }
        }
        troops.sort(
            java.util.Comparator.comparingInt((Unit u) -> -u.getUnitAttachment().getTransportCost())
                .thenComparing(u -> u.getId().toString()));
        int left = troops.size();
        for (final Unit u : troops) {
          final int cost = u.getUnitAttachment().getTransportCost();
          if (left <= 1 || cost > room) {
            continue;
          }
          if (del.performMove(
                  new games.strategy.engine.data.MoveDescription(
                      List.of(u), new games.strategy.engine.data.Route(land, from), Map.of(u, tr)))
              .isEmpty()) {
            room -= cost;
            left--;
            loaded++;
            used.add(u);
          }
        }
      }
    }
    return loaded;
  }

  /**
   * The non-combat move: the transports and the warships gather in the port, if it still holds with
   * them and the ships bought this turn. Returns the units there.
   */
  static Set<Unit> raduna(
      final ProData proData, final ProOddsCalculator calc, final IMoveDelegate del) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> out = new LinkedHashSet<>();
    final Territory z =
        stato(data, player)
            .map(Stato::zona)
            .map(n -> data.getMap().getTerritoryOrNull(n))
            .orElse(null);
    if (z == null || !SbarcoConcentrato.libera(player).test(z)) {
      return out;
    }
    final Map<Unit, Territory> ships = inPortata(data, player, z, false);
    final Set<Unit> all = new LinkedHashSet<>(ships.keySet());
    all.addAll(player.getMatches(Matches.unitIsSea()));
    final double risk =
        rischio(
            proData,
            calc,
            z,
            minaccia(minacce(proData, calc, Set.of(z)), z, nemici(data, player)),
            difensori(data, player, z, all));
    final boolean holds = risk <= SbarcoUk.Config.get().sogliaRischio();
    if (holds) {
      out.addAll(SbarcoConcentrato.muovi(data, player, del, List.copyOf(ships.keySet()), z));
    }
    final JsonObject row = new JsonObject();
    row.addProperty("raduno", z.getName());
    row.addProperty("rischio_pct", AlleatiR5.round1(risk));
    row.addProperty("regge", holds);
    row.add("navi", TrasportiProtetti.perTipo(List.copyOf(out)));
    final com.google.gson.JsonArray near = new com.google.gson.JsonArray();
    SbarcoConcentrato.distanze(data, List.of(z), SbarcoUk.Config.get().passiMare() + 1, t -> true)
        .forEach(
            (t, d) ->
                t.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsSea()))
                    .forEach(
                        u ->
                            near.add(
                                u.getType().getName()
                                    + " "
                                    + t.getName()
                                    + " passi "
                                    + d
                                    + " movimento "
                                    + u.getMovementLeft().intValue())));
    row.add("navi_vicine", near);
    row.addProperty("caccia_in_difesa", AlleatiR5.scramble(data, player, z).size());
    IndicazioniP6.registra(
        data,
        player,
        SbarcoUk.TIPO,
        holds ? "SBARCO_UK_RADUNO" : "SBARCO_UK_RADUNO_ESPOSTO",
        holds
            ? "trasporti e navi insieme davanti a casa, sotto i caccia"
            : "il porto non regge: i trasporti cercano una zona piu' sicura",
        row);
    return out;
  }
}
