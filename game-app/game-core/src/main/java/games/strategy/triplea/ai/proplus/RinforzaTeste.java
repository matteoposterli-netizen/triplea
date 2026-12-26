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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * RINFORZA TESTE (26/12, Matteo), switch {@code rinforza_teste}, off, in no box, data {@value
 * #RESOURCE}; only with {@link TieniTesta} on. After the landings of the turn and the feeding of
 * {@link TieniTesta}, the transports left with troops unload on the most valuable bridgehead: with
 * no new target, reinforcing is the normal choice, and the troops stay on board only if the
 * bridgehead is lost. Measured before (30 games): in 42 waits on board, 14 for transports exposed
 * without their escort, 5 with the troops in reach of a bridgehead that "does not hold", 9 fed with
 * the fewest units. The escort goes first to the zone where the troops unload.
 *
 * <p>With the same switch the USA order troops abroad only in the factories owned when the turn
 * starts: the purchase is planned after a simulated turn, and a factory taken in it cannot produce.
 */
final class RinforzaTeste {
  private RinforzaTeste() {}

  static final String RESOURCE = "proplus/strategia/rinforza-teste.json";

  record Config(
      double ripresaMassima, double costoMinimo, double costoFuturo, double sogliaRischio) {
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
          cache =
              new Config(
                  v(p, "ripresa_massima_pct"),
                  v(p, "costo_minimo_pct"),
                  v(p, "costo_futuro_pct"),
                  v(p, "soglia_rischio"));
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
   * turn, or with the cargo still at sea too.
   */
  static boolean vale(
      final double retake, final double price, final double priceLater, final Config c) {
    return retake <= c.ripresaMassima()
        || price >= c.costoMinimo()
        || priceLater >= c.costoFuturo();
  }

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
    final Set<GamePlayer> axis = new LinkedHashSet<>();
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      if (player.isAtWar(p)) {
        axis.add(p);
      }
    }
    final TieniTesta.Config tc = TieniTesta.Config.get();
    final Map<Territory, Double> value = TieniTesta.teste(proData, tc);
    final List<Territory> order = new ArrayList<>(value.keySet());
    order.sort(
        Comparator.<Territory>comparingDouble(value::get)
            .reversed()
            .thenComparing(Territory::getName));
    final JsonArray rows = new JsonArray();
    int ashore = 0;
    for (final Territory t : order.subList(0, Math.min(tc.massimo(), order.size()))) {
      final JsonObject o = new JsonObject();
      o.addProperty("territorio", t.getName());
      o.addProperty("valore", AlleatiR5.round1(value.get(t)));
      rows.add(o);
      final Set<Unit> busy = new LinkedHashSet<>(done);
      busy.addAll(used);
      List<PonteRegnoUnito.Viaggio> go =
          liberi(
              PonteConcentrato.piano(proData, calc, t, o, Map.of(), c.sogliaRischio()), busy, st);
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
                  PonteConcentrato.piano(
                      proData, calc, t, row, Map.of(z, escort), c.sogliaRischio()),
                  busy,
                  st);
          if (carico(with).size() > carico(go).size()) {
            go = with;
            covered = z;
            o.add("zone_con_scorta", row.get("zone"));
          }
        }
      }
      if (go.isEmpty()) {
        o.addProperty("stato", loadable == 0 ? "nessun_carico" : "esposti");
        continue;
      }
      if (!vale(proData, calc, t, axis, go, busy, c, o)) {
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
                    && v.carico.stream()
                        .noneMatch(
                            u -> busy.contains(u) || st.comuni.contains(u.getId().toString())))
        .toList();
  }

  private static List<Unit> carico(final List<PonteRegnoUnito.Viaggio> trips) {
    final List<Unit> out = new ArrayList<>();
    trips.forEach(v -> out.addAll(v.carico));
    return out;
  }

  private static boolean vale(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Set<GamePlayer> axis,
      final List<PonteRegnoUnito.Viaggio> go,
      final Set<Unit> busy,
      final Config c,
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
      return true;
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
    return vale(retake, price, priceLater, c);
  }
}
