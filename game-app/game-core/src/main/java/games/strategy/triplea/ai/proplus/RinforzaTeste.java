package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * RINFORZA TESTE (26/12, Matteo), switch {@code rinforza_teste}, in the Allies box, data {@value
 * #RESOURCE}; only with {@link TieniTesta} on. After the landings of the turn and the feeding of
 * {@link TieniTesta}, the transports left with troops unload on the bridgehead that holds best:
 * with no new target, reinforcing is the normal choice, and the troops stay on board where the
 * enemy takes the bridgehead back at a low price (27/12: 43% of the reinforcements went there, 59%
 * of them lost in a round). What stays on board gathers one turn from a bridgehead that holds.
 * Measured before (30 games): in 42 waits on board, 14 for transports exposed without their escort,
 * 5 with the troops in reach of a bridgehead that "does not hold", 9 fed with the fewest units. The
 * escort goes first to the zone where the troops unload.
 *
 * <p>With the same switch the USA order troops abroad only in the factories owned when the turn
 * starts: the purchase is planned after a simulated turn, and a factory taken in it cannot produce.
 */
final class RinforzaTeste {
  private RinforzaTeste() {}

  static final String RESOURCE = "proplus/strategia/rinforza-teste.json";

  record Config(
      double ripresaMassima, double costoMinimo, double sogliaRischio, Set<String> radunoVicino) {
    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = RinforzaTeste.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          final JsonObject p =
              JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                  .getAsJsonObject()
                  .getAsJsonObject("parametri");
          final Set<String> near = new LinkedHashSet<>();
          p.getAsJsonObject("raduno_vicino")
              .getAsJsonArray("valore")
              .forEach(e -> near.add(e.getAsString()));
          cache =
              new Config(
                  v(p, "ripresa_massima_pct"),
                  v(p, "costo_minimo_pct"),
                  v(p, "soglia_rischio"),
                  Set.copyOf(near));
        } catch (final IOException e) {
          throw new IllegalStateException("File di rinforza_teste non valido: " + e, e);
        }
      }
      return cache;
    }

    private static double v(final JsonObject p, final String key) {
      return p.getAsJsonObject(key).get("valore").getAsDouble();
    }
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return TieniTesta.attiva(data, player)
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.RINFORZA_TESTE);
  }

  // ============================================================================ factories

  private record Inizio(int round, Set<String> terre) {}

  private static final Map<String, Inizio> INIZIO = new HashMap<>();

  /** The own land when the turn starts, on the real game. */
  static void inizioTurno(final GameState data, final GamePlayer player) {
    synchronized (INIZIO) {
      INIZIO.remove(player.getName());
      if (!attiva(data, player)) {
        return;
      }
      final Set<String> own = new HashSet<>();
      for (final Territory t : data.getMap().getTerritories()) {
        if (!t.isWater() && t.isOwnedBy(player)) {
          own.add(t.getName());
        }
      }
      INIZIO.put(player.getName(), new Inizio(data.getSequence().getRound(), own));
    }
  }

  /** Whether a factory in {@code t} can produce this turn; always true with the switch off. */
  static boolean produce(final GameState data, final GamePlayer player, final Territory t) {
    if (!attiva(data, player)) {
      return true;
    }
    synchronized (INIZIO) {
      final Inizio i = INIZIO.get(player.getName());
      return i == null
          || i.round() != data.getSequence().getRound()
          || i.terre().contains(t.getName());
    }
  }

  // =========================================================================== reinforcement

  /**
   * Whether the bridgehead is worth the troops (pure): the enemy retakes it at most {@code
   * ripresaMassima} of the times, or the price is enough with the units there after the ally's
   * turn.
   */
  static boolean vale(final double retake, final double price, final Config c) {
    return retake <= c.ripresaMassima() || price >= c.costoMinimo();
  }

  /** How well a bridgehead holds with the troops that can go there. */
  record Tenuta(Territory testa, double ripresa, double costo, double valore) {}

  /** The best held first (pure): fewest retakes, then the highest price, then the value. */
  static List<Tenuta> ordine(final List<Tenuta> all) {
    final List<Tenuta> out = new ArrayList<>(all);
    out.sort(
        Comparator.comparingDouble(Tenuta::ripresa)
            .thenComparingDouble(h -> -h.costo())
            .thenComparingDouble(h -> -h.valore())
            .thenComparing(h -> h.testa().getName()));
    return out;
  }

  /**
   * The zones from which the force on board reaches, next turn, an unload zone of a bridgehead that
   * holds with the troops there now, with its name; empty with the switch off or for the nations
   * not in {@code raduno_vicino}.
   */
  static Map<Territory, String> raduno(
      final ProData proData, final ProOddsCalculator calc, final List<Unit> onBoard) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Map<Territory, String> out = new LinkedHashMap<>();
    final Config c = Config.get();
    if (onBoard.isEmpty()
        || !attiva(data, player)
        || !c.radunoVicino().contains(player.getName())) {
      return out;
    }
    final int move =
        onBoard.stream().mapToInt(u -> u.getUnitAttachment().getMovement(player)).min().orElse(0);
    final Set<GamePlayer> axis = nemici(data, player);
    final TieniTesta.Config tc = TieniTesta.Config.get();
    final Map<Territory, Double> value = TieniTesta.teste(proData, tc);
    final List<Tenuta> held = new ArrayList<>();
    for (final Territory t : migliori(value, tc)) {
      final Tenuta h =
          tenuta(proData, calc, t, axis, List.of(), Set.of(), value.get(t), new JsonObject());
      if (vale(h.ripresa(), h.costo(), c)) {
        held.add(h);
      }
    }
    final Predicate<Territory> free = SbarcoConcentrato.libera(player);
    for (final Tenuta h : ordine(held)) {
      final List<Territory> unload =
          data.getMap().getNeighbors(h.testa(), Matches.territoryIsWater()).stream()
              .filter(free)
              .toList();
      if (!unload.isEmpty()) {
        SbarcoConcentrato.distanze(data, unload, move, free)
            .keySet()
            .forEach(z -> out.putIfAbsent(z, h.testa().getName()));
      }
    }
    return out;
  }

  private static Set<GamePlayer> nemici(final GameData data, final GamePlayer player) {
    final Set<GamePlayer> axis = new LinkedHashSet<>();
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      if (player.isAtWar(p)) {
        axis.add(p);
      }
    }
    return axis;
  }

  /** The bridgeheads looked at: the most valuable, at most as many as {@link TieniTesta}'s. */
  private static List<Territory> migliori(
      final Map<Territory, Double> value, final TieniTesta.Config tc) {
    final List<Territory> order = new ArrayList<>(value.keySet());
    order.sort(
        Comparator.<Territory>comparingDouble(value::get)
            .reversed()
            .thenComparing(Territory::getName));
    return List.copyOf(order.subList(0, Math.min(tc.massimo(), order.size())));
  }

  /** The trips to a bridgehead; {@code coperta}: the zone that needs the escort first. */
  private record Viaggi(List<PonteRegnoUnito.Viaggio> go, @Nullable Territory coperta) {}

  /**
   * The non-combat move, after {@link TieniTesta}: the troops still on board (and those at the
   * ports in reach) go ashore. {@code done}: units already used. Returns the units used.
   */
  static Set<Unit> nonCombattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final SbarcoConcentrato.Stato st,
      final Set<Unit> done) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> used = new LinkedHashSet<>();
    if (!attiva(data, player)) {
      return used;
    }
    final Config c = Config.get();
    final Set<GamePlayer> axis = nemici(data, player);
    final TieniTesta.Config tc = TieniTesta.Config.get();
    final Map<Territory, Double> value = TieniTesta.teste(proData, tc);
    // where the troops hold best together, not the most valuable first
    final List<Tenuta> before = new ArrayList<>();
    for (final Territory t : migliori(value, tc)) {
      final JsonObject o = new JsonObject();
      before.add(
          tenuta(
              proData,
              calc,
              t,
              axis,
              viaggi(proData, calc, t, done, st, c, o).go(),
              done,
              value.get(t),
              o));
    }
    final JsonArray rows = new JsonArray();
    int ashore = 0;
    for (final Tenuta h : ordine(before)) {
      final Territory t = h.testa();
      final JsonObject o = new JsonObject();
      o.addProperty("territorio", t.getName());
      o.addProperty("valore", AlleatiR5.round1(value.get(t)));
      rows.add(o);
      final Set<Unit> busy = new LinkedHashSet<>(done);
      busy.addAll(used);
      final Viaggi trips = viaggi(proData, calc, t, busy, st, c, o);
      List<PonteRegnoUnito.Viaggio> go = trips.go();
      final Territory covered = trips.coperta();
      final int loadable = o.has("unita_caricabili") ? o.get("unita_caricabili").getAsInt() : 0;
      if (go.isEmpty()) {
        o.addProperty("stato", loadable == 0 ? "nessun_carico" : "esposti");
        continue;
      }
      final Tenuta now = tenuta(proData, calc, t, axis, go, busy, value.get(t), o);
      if (!vale(now.ripresa(), now.costo(), c)) {
        o.addProperty("stato", "persa");
        continue;
      }
      if (covered != null) {
        final Territory z = covered;
        final List<Unit> transports =
            go.stream().filter(v -> v.zona.equals(z)).map(v -> v.trasporto).toList();
        if (!transports.isEmpty()) {
          final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
          tm.populateEnemyAttackOptionsOfEveryEnemy(List.of(z), List.of(z));
          final Set<Unit> held = new LinkedHashSet<>(busy);
          // the escort leaves the other transports alone, not the ones that unload here
          final JsonObject moved =
              SbarcoConcentrato.scorta(
                  proData,
                  calc,
                  tm,
                  axis,
                  del,
                  z,
                  transports,
                  held,
                  false,
                  IndicazioniP6.Config.get());
          held.removeAll(busy);
          used.addAll(held);
          o.add("scorta", moved);
          if (moved.get("vittoria_nemica_dopo").getAsDouble() > c.sogliaRischio()
              && !moved.get("scorta_basta").getAsBoolean()) {
            go = go.stream().filter(v -> !v.zona.equals(z)).toList();
          }
        }
      }
      int here = 0;
      for (final PonteRegnoUnito.Viaggio v : go) {
        final int n = PonteRegnoUnito.esegui(del, v, t);
        if (n > 0) {
          here += n;
          used.add(v.trasporto);
          used.addAll(v.carico);
          st.aBordo.remove(v.trasporto.getId().toString());
        }
      }
      if (here > 0) {
        t.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsLand())).forEach(used::add);
      }
      ashore += here;
      o.addProperty("stato", here > 0 ? "rinforzata" : "mosse_rifiutate");
      o.addProperty("unita_scaricate", here);
    }
    if (!rows.isEmpty()) {
      int left = 0;
      for (final Unit tr : SbarcoConcentrato.caricati(data, player)) {
        left += tr.getTransporting().size();
      }
      final JsonObject row = new JsonObject();
      row.add("teste", rows);
      row.addProperty("unita_scaricate", ashore);
      row.addProperty("unita_ancora_a_bordo", left);
      IndicazioniP6.registra(
          data,
          player,
          TieniTesta.TIPO,
          ashore > 0 ? "TIENI_TESTA_RINFORZO" : "TIENI_TESTA_NESSUN_RINFORZO",
          ashore > 0
              ? "nessun bersaglio nuovo per queste truppe: rinforzano la testa di ponte"
              : "nessun rinforzo oltre a quelli gia' decisi",
          row);
    }
    return used;
  }

  /** The trips of the free transports to {@code t}, with the escort that can go there first. */
  private static Viaggi viaggi(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Set<Unit> busy,
      final SbarcoConcentrato.Stato st,
      final Config c,
      final JsonObject o) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    List<PonteRegnoUnito.Viaggio> go =
        liberi(PonteConcentrato.piano(proData, calc, t, o, Map.of(), c.sogliaRischio()), busy, st);
    Territory covered = null;
    final int loadable = o.has("unita_caricabili") ? o.get("unita_caricabili").getAsInt() : 0;
    if (carico(go).size() < loadable) {
      // the escort that can be in the zone this turn
      final Set<Unit> still = new LinkedHashSet<>(busy);
      still.addAll(ForzaSbarco.trasporti(data, player));
      for (final Territory z : data.getMap().getNeighbors(t, Matches.territoryIsWater())) {
        if (!SbarcoConcentrato.libera(player).test(z)) {
          continue;
        }
        final List<Unit> escort =
            ScortaSbarco.candidati(data, player, z, still, Set.of()).stream()
                .flatMap(List::stream)
                .toList();
        if (escort.isEmpty()) {
          continue;
        }
        final JsonObject row = new JsonObject();
        final List<PonteRegnoUnito.Viaggio> with =
            liberi(
                PonteConcentrato.piano(proData, calc, t, row, Map.of(z, escort), c.sogliaRischio()),
                busy,
                st);
        if (carico(with).size() > carico(go).size()) {
          go = with;
          covered = z;
          o.add("zone_con_scorta", row.get("zone"));
        }
      }
    }
    return new Viaggi(go, covered);
  }

  /** Kept for the ally's landing, or a guard of a place left this turn (PARTENZA DIFESA). */
  static boolean tenuta(final Unit u, final SbarcoConcentrato.Stato st) {
    final String id = u.getId().toString();
    return st.comuni.contains(id) || st.rete.guardie.contains(id);
  }

  private static List<PonteRegnoUnito.Viaggio> liberi(
      @Nullable final List<PonteRegnoUnito.Viaggio> trips,
      final Set<Unit> busy,
      final SbarcoConcentrato.Stato st) {
    if (trips == null) {
      return List.of();
    }
    return trips.stream()
        .filter(
            v ->
                !busy.contains(v.trasporto)
                    && !st.comuni.contains(v.trasporto.getId().toString())
                    && v.carico.stream().noneMatch(u -> busy.contains(u) || tenuta(u, st)))
        .toList();
  }

  private static List<Unit> carico(final List<PonteRegnoUnito.Viaggio> trips) {
    final List<Unit> out = new ArrayList<>();
    trips.forEach(v -> out.addAll(v.carico));
    return out;
  }

  private static Tenuta tenuta(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Set<GamePlayer> axis,
      final List<PonteRegnoUnito.Viaggio> go,
      final Set<Unit> busy,
      final double value,
      final JsonObject o) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(List.of(t), List.of(t));
    final ProTerritory max = tm.getEnemyAttackOptions().getMax(t);
    final List<Unit> att = new ArrayList<>();
    final List<Unit> bombard = new ArrayList<>();
    if (max != null) {
      final Set<Unit> all = new LinkedHashSet<>(max.getMaxUnits());
      all.addAll(max.getMaxAmphibUnits());
      all.stream().filter(u -> axis.contains(u.getOwner())).forEach(att::add);
      max.getMaxBombardUnits().stream()
          .filter(u -> axis.contains(u.getOwner()))
          .forEach(bombard::add);
    }
    if (att.isEmpty()) {
      return new Tenuta(t, 0, 100, value);
    }
    att.sort(Comparator.comparing(u -> u.getId().toString()));
    final Set<Unit> now = new LinkedHashSet<>();
    for (final Unit u : t.getUnits()) {
      if ((u.isOwnedBy(player) || player.isAllied(u.getOwner()))
          && Matches.unitIsLand().test(u)
          && !Matches.unitIsInfrastructure().test(u)) {
        now.add(u);
      }
    }
    now.addAll(carico(go));
    now.addAll(ReteSbarchi.rinforzi(data, player, t));
    final Set<Unit> later = new LinkedHashSet<>(now);
    for (final Unit tr : SbarcoConcentrato.caricati(data, player)) {
      if (!busy.contains(tr)) {
        later.addAll(tr.getTransporting());
      }
    }
    final double retake = TieniTesta.ripresa(proData, calc, t, att, bombard, now, List.of());
    final double price = TieniTesta.costo(proData, calc, t, att, bombard, List.copyOf(now));
    final double priceLater =
        later.size() == now.size()
            ? price
            : TieniTesta.costo(proData, calc, t, att, bombard, List.copyOf(later));
    o.addProperty("unita_asse_in_portata", att.size());
    o.addProperty("difensori_dopo", now.size());
    o.addProperty("ripresa_pct", AlleatiR5.round1(retake));
    o.addProperty("costo_nemico_pct", AlleatiR5.round1(price));
    o.addProperty("costo_nemico_futuro_pct", AlleatiR5.round1(priceLater));
    return new Tenuta(t, retake, price, value);
  }
}
