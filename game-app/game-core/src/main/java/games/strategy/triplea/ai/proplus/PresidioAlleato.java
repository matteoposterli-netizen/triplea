package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProNationalObjectiveUtils;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntToDoubleFunction;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * Step PRESIDIO ALLEATO (20/12), switches {@link StrategaInterruttori#PRESIDIO_ALLEATO} (moves) and
 * {@link StrategaInterruttori#PRESIDIO_OMBRA} (computes and writes only), data {@value #RESOURCE},
 * default off. In the non-combat move of the USA and the UK, after the attack landings of {@link
 * SbarcoConcentrato} and of the network: the free troops on board (loaded transports no lever
 * holds, or empty transports already next to a port with free troops) land on an own or allied base
 * of value threatened by the Axis, if the base then holds:
 *
 * <ol>
 *   <li>value = the PUs of the national objectives riding on it ({@link
 *       ProNationalObjectiveUtils#stake}) + production + victory city or capital; never a base
 *       without value;
 *   <li>hold = the Axis' best counterattack (Hard's estimate) against the defenders there, the
 *       troops landed and the land reinforcements of the allied nations that move before the
 *       counterattack (booked with {@link CatenaSbarchi#prenota}: their nations move them there
 *       first); the Axis retakes it at most {@code ripresa_massima}%;
 *   <li>the fewest transports that are enough; a base that holds already or never holds is left;
 *   <li>the transports stay next to it with the smallest escort that is enough; without it they
 *       unload only if their expected loss is below the base's value;
 *   <li>the garrison stays (Hard leaves it alone in its non-combat move) while the base is
 *       threatened.
 * </ol>
 *
 * Every decision goes to the register (type {@value #TIPO}).
 */
public final class PresidioAlleato {
  private PresidioAlleato() {}

  public static final String RESOURCE = "proplus/strategia/presidio-alleato.json";
  public static final String KEY = "Pro+ presidio alleato: ";
  static final String TIPO = "presidio_alleato";

  record Config(
      boolean diDefault,
      List<String> nazioni,
      List<String> monitorati,
      double ripresaMassima,
      int maxBasiValutate,
      int maxBasiTurno,
      double valoreCitta,
      int distanzaLontane) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in =
            PresidioAlleato.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello step PRESIDIO ALLEATO non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final List<String> nations = new ArrayList<>();
      v(o, "nazioni").getAsJsonArray().forEach(e -> nations.add(e.getAsString()));
      final List<String> watched = new ArrayList<>();
      v(o, "territori_monitorati").getAsJsonArray().forEach(e -> watched.add(e.getAsString()));
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          v(o, "acceso_di_default").getAsBoolean(),
          List.copyOf(nations),
          List.copyOf(watched),
          v(p, "ripresa_massima").getAsDouble(),
          v(p, "max_basi_valutate").getAsInt(),
          v(p, "max_basi_turno").getAsInt(),
          v(p, "valore_citta").getAsDouble(),
          v(p, "distanza_lontane").getAsInt());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      final JsonElement e = o.get(key);
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  // ============================================================================== activation

  /** The moving switch on for {@code player}'s alliance (any nation: also the booked ones). */
  static boolean acceso(final GameState data, @Nullable final GamePlayer player) {
    return interruttore(data, player, StrategaInterruttori.PRESIDIO_ALLEATO);
  }

  /** The shadow switch on (and the moving one off): computes and writes, moves nothing. */
  static boolean ombra(final GameState data, @Nullable final GamePlayer player) {
    return !acceso(data, player) && interruttore(data, player, StrategaInterruttori.PRESIDIO_OMBRA);
  }

  /** On for {@code player}: a nation of the data played by Pro+, one of the two switches on. */
  public static boolean attivo(final GameState data, @Nullable final GamePlayer player) {
    if (player == null || data == null || !Config.get().nazioni().contains(player.getName())) {
      return false;
    }
    return Stratega.gioca(data, player) && (acceso(data, player) || ombra(data, player));
  }

  private static boolean interruttore(
      final GameState data, @Nullable final GamePlayer player, final StrategaInterruttori s) {
    if (player == null || data == null) {
      return false;
    }
    return ProPlusSettings.allianceOf(data, player)
        .map(a -> s.acceso(data.getProperties(), a))
        .orElse(false);
  }

  // ============================================================================== the state

  /** A garrison: the units landed on a base in a round. */
  record Presidio(String base, List<String> unita, int round) {}

  /** The nation's counters and garrisons, saved in the game as JSON (strings only). */
  static final class Stato {
    int turni;
    int turniConBase;
    int eseguiti;
    int unitaSbarcate;
    int mantenuti;
    final List<Presidio> presidi = new ArrayList<>();

    static Stato leggi(final GameProperties props, final String nation) {
      final Stato s = new Stato();
      if (!(props.get(KEY + nation) instanceof String json) || json.isBlank()) {
        return s;
      }
      try {
        final JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        s.turni = o.get("turni").getAsInt();
        s.turniConBase = o.get("turni_con_base").getAsInt();
        s.eseguiti = o.get("eseguiti").getAsInt();
        s.unitaSbarcate = o.get("unita_sbarcate").getAsInt();
        s.mantenuti = o.get("mantenuti").getAsInt();
        for (final JsonElement e : o.getAsJsonArray("presidi")) {
          final JsonObject x = e.getAsJsonObject();
          final List<String> ids = new ArrayList<>();
          x.getAsJsonArray("unita").forEach(i -> ids.add(i.getAsString()));
          s.presidi.add(
              new Presidio(
                  x.get("base").getAsString(), List.copyOf(ids), x.get("round").getAsInt()));
        }
      } catch (final RuntimeException e) {
        ProLogger.warn("[Pro+] PRESIDIO: stato non leggibile, si riparte: " + e);
        return new Stato();
      }
      return s;
    }

    JsonObject json() {
      final JsonObject o = new JsonObject();
      o.addProperty("turni", turni);
      o.addProperty("turni_con_base", turniConBase);
      o.addProperty("eseguiti", eseguiti);
      o.addProperty("unita_sbarcate", unitaSbarcate);
      o.addProperty("mantenuti", mantenuti);
      final JsonArray a = new JsonArray();
      for (final Presidio p : presidi) {
        final JsonObject j = new JsonObject();
        j.addProperty("base", p.base());
        final JsonArray ids = new JsonArray();
        p.unita().forEach(ids::add);
        j.add("unita", ids);
        j.addProperty("round", p.round());
        a.add(j);
      }
      o.add("presidi", a);
      return o;
    }

    void scrivi(final GameProperties props, final String nation) {
      props.set(KEY + nation, (Serializable) null);
      props.set(KEY + nation, json().toString());
    }
  }

  // ============================================================================== pure rules

  /** The value of a base in PUs (pure): objectives riding on it + production + city. */
  static double valore(
      final double stake, final int produzione, final boolean citta, final double valoreCitta) {
    return Math.max(0, stake) + Math.max(0, produzione) + (citta ? valoreCitta : 0);
  }

  /**
   * The fewest loads that are enough (pure): the smallest {@code k} in 1..{@code n} whose retake
   * {@code ripresa(k)} is at most {@code soglia}, by bisection (the retake falls as loads are
   * added); -1 if not even {@code n} is enough. {@code ripresa} is asked at most about log2(n) + 1
   * times.
   */
  static int minimo(final int n, final IntToDoubleFunction ripresa, final double soglia) {
    if (n <= 0 || ripresa.applyAsDouble(n) > soglia) {
      return -1;
    }
    int lo = 1;
    int hi = n;
    while (lo < hi) {
      final int mid = (lo + hi) / 2;
      if (ripresa.applyAsDouble(mid) <= soglia) {
        hi = mid;
      } else {
        lo = mid + 1;
      }
    }
    return hi;
  }

  /**
   * The unload with exposed transports (pure): allowed if the escort is enough, else only if the
   * expected loss of the transports (in each zone the enemy's win x their TUV) is below the base's
   * value.
   */
  static boolean scaricoAmmesso(
      final double vittoriaNemica,
      final double sogliaScorta,
      final double perditaAttesa,
      final double valoreBase) {
    return vittoriaNemica <= sogliaScorta || perditaAttesa < valoreBase;
  }

  // ============================================================================== the move

  /** A load: a transport, the zone it is in, the port it loads at (null: loaded), its cargo. */
  private record Carico(
      Unit trasporto, Territory zona, @Nullable Territory porto, List<Unit> carico) {
    double difesa() {
      double d = 0;
      for (final Unit u : carico) {
        d += u.getUnitAttachment().getDefense(u.getOwner());
      }
      return d;
    }
  }

  /** A candidate base: the reachable loads with their route to the unload zone. */
  private record Base(Territory t, double valore, List<Carico> carichi, Map<Carico, Route> rotte) {}

  /**
   * The non-combat move (real board, before Hard's): the garrisons that stay, then the landings on
   * the bases (none with presidio_ombra). Returns the units Hard must leave alone. Never throws.
   */
  public static Set<Unit> nonCombattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Set<Unit> held) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> out = new LinkedHashSet<>();
    try {
      final Config cfg = Config.get();
      final boolean move = acceso(data, player);
      final Stato s = Stato.leggi(data.getProperties(), player.getName());
      final int round = data.getSequence().getRound();
      final Set<GamePlayer> enemies = nemici(data, player);
      if (enemies.isEmpty()) {
        return out;
      }
      s.turni++;
      final Set<Unit> busy = new HashSet<>(held);
      // 1. the loads: loaded transports and empty ones next to a port with free troops
      final List<Carico> loads = carichi(proData, calc, busy);
      // 2. the candidate bases reachable this turn, by value
      final List<Base> bases = new ArrayList<>();
      final Set<Territory> watch = new LinkedHashSet<>();
      for (final Presidio p : s.presidi) {
        Optional.ofNullable(data.getMap().getTerritoryOrNull(p.base())).ifPresent(watch::add);
      }
      for (final Territory t : data.getMap().getTerritories()) {
        if (t.isWater() || t.getOwner().isNull() || !player.isAllied(t.getOwner())) {
          continue;
        }
        if (t.isOwnedBy(player)
            && TerritoryAttachment.get(t).map(TerritoryAttachment::isCapital).orElse(false)) {
          continue;
        }
        final double v = valoreDi(player, t, cfg);
        if (v <= 0) {
          continue;
        }
        final Base b = raggiungibile(data, player, t, v, loads);
        if (b != null) {
          bases.add(b);
        }
      }
      bases.sort(
          Comparator.comparingDouble((Base b) -> -b.valore()).thenComparing(b -> b.t().getName()));
      // the Axis' attack options on every reachable base, its unload zones and the garrisons
      bases.forEach(b -> watch.add(b.t()));
      final Set<Territory> all = new LinkedHashSet<>(watch);
      for (final Base b : bases) {
        b.rotte().values().forEach(r -> all.add(r.getEnd()));
      }
      final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
      if (!all.isEmpty()) {
        tm.populateEnemyAttackOptionsOfEveryEnemy(all, all);
      }
      // only the threatened bases count for the cap (a base the Axis cannot reach needs nothing)
      final List<Base> threatened =
          bases.stream()
              .filter(b -> !attacco(tm, b.t(), enemies, proData).unita().isEmpty())
              .toList();
      final List<Base> eval =
          threatened.subList(0, Math.min(threatened.size(), cfg.maxBasiValutate()));
      // 3. the garrisons of the earlier rounds stay while their base is threatened
      final JsonArray kept = mantieni(data, player, tm, enemies, s, round, out);
      // 4. the bases
      final JsonArray chosen = new JsonArray();
      final JsonArray left = new JsonArray();
      final Set<Unit> usedLoads = new HashSet<>();
      int done = 0;
      for (final Base b : eval) {
        final JsonObject row = new JsonObject();
        row.addProperty("base", b.t().getName());
        row.addProperty("valore", AlleatiR5.round1(b.valore()));
        row.addProperty(
            "obiettivi_pu", AlleatiR5.round1(ProNationalObjectiveUtils.stake(player, b.t())));
        if (done >= cfg.maxBasiTurno()) {
          row.addProperty("motivo", "gia' " + done + " basi questo turno");
          left.add(row);
          continue;
        }
        final List<Carico> mine =
            b.carichi().stream()
                .filter(c -> !usedLoads.contains(c.trasporto()))
                .sorted(
                    Comparator.comparingDouble((Carico c) -> -c.difesa())
                        .thenComparingInt(c -> b.rotte().get(c).numberOfSteps())
                        .thenComparing(c -> c.trasporto().getId().toString()))
                .toList();
        row.addProperty("carichi_raggiungibili", mine.size());
        final Attacco att = attacco(tm, b.t(), enemies, proData);
        if (att.unita().isEmpty()) {
          row.addProperty("motivo", "non minacciata");
          left.add(row);
          continue;
        }
        row.addProperty("contrattacco_nazione", att.nazione());
        row.addProperty("unita_asse_in_portata", att.unita().size());
        final List<Unit> rinforzi = rinforzi(data, player, b.t(), att.nazione());
        row.addProperty("rinforzi_alleati", rinforzi.size());
        final Map<Integer, Double> memo = new HashMap<>();
        final IntToDoubleFunction ripresa =
            k ->
                memo.computeIfAbsent(
                    k,
                    kk -> {
                      final List<Unit> ours = new ArrayList<>();
                      mine.subList(0, kk).forEach(c -> ours.addAll(c.carico()));
                      return ripresa(proData, calc, b.t(), att, ours, rinforzi);
                    });
        final double before = ripresa.applyAsDouble(0);
        row.addProperty("ripresa_asse_prima", AlleatiR5.round1(before));
        if (before <= cfg.ripresaMassima()) {
          row.addProperty("motivo", "tiene gia'");
          left.add(row);
          continue;
        }
        if (mine.isEmpty()) {
          row.addProperty("motivo", "nessun carico libero la raggiunge");
          left.add(row);
          continue;
        }
        final int k = minimo(mine.size(), ripresa, cfg.ripresaMassima());
        row.addProperty(
            "ripresa_asse_con_tutto", AlleatiR5.round1(ripresa.applyAsDouble(mine.size())));
        if (k < 0) {
          row.addProperty("motivo", "non tenibile nemmeno con tutti i carichi");
          left.add(row);
          continue;
        }
        final List<Carico> send = mine.subList(0, k);
        final double after = ripresa.applyAsDouble(k);
        row.addProperty("ripresa_asse_dopo", AlleatiR5.round1(after));
        row.addProperty("trasporti", k);
        int units = 0;
        for (final Carico c : send) {
          units += c.carico().size();
        }
        row.addProperty("unita", units);
        // 5. the transports' exposure in the unload zones
        final JsonObject exposure = esposizione(proData, calc, tm, enemies, b, send, busy);
        row.add("trasporti_esposti", exposure);
        if (!exposure.get("ammesso").getAsBoolean()) {
          row.addProperty("motivo", "trasporti esposti: perdita attesa oltre il valore della base");
          left.add(row);
          continue;
        }
        s.turniConBase += done == 0 ? 1 : 0;
        done++;
        send.forEach(c -> usedLoads.add(c.trasporto()));
        if (!move) {
          row.addProperty("ombra", true);
          chosen.add(row);
          continue;
        }
        // 6. the move: load at the port, sail, unload; the escort; the reinforcements booked
        final List<Unit> landed = esegui(data, player, del, b, send, out);
        busy.addAll(out);
        row.addProperty("unita_sbarcate", landed.size());
        final Map<Territory, List<Unit>> byZone = new LinkedHashMap<>();
        for (final Carico c : send) {
          if (out.contains(c.trasporto())) {
            byZone
                .computeIfAbsent(b.rotte().get(c).getEnd(), z -> new ArrayList<>())
                .add(c.trasporto());
          }
        }
        final JsonArray escorts = new JsonArray();
        for (final var e : byZone.entrySet()) {
          escorts.add(
              SbarcoConcentrato.scorta(
                  proData,
                  calc,
                  tm,
                  enemies,
                  del,
                  e.getKey(),
                  e.getValue(),
                  out,
                  false,
                  IndicazioniP6.Config.get()));
        }
        row.add("scorta", escorts);
        if (!landed.isEmpty()) {
          s.eseguiti++;
          s.unitaSbarcate += landed.size();
          s.presidi.add(
              new Presidio(
                  b.t().getName(), landed.stream().map(u -> u.getId().toString()).toList(), round));
          CatenaSbarchi.prenota(data, player, b.t(), rinforzi);
        }
        registra(
            data,
            player,
            "PRESIDIO_ESEGUITO",
            "presidio: le truppe libere sbarcano su "
                + b.t().getName()
                + " (ripresa dell'Asse "
                + Math.round(before)
                + "% -> "
                + Math.round(after)
                + "%)",
            row);
        chosen.add(row);
      }
      final JsonObject turn = new JsonObject();
      turn.addProperty("carichi_liberi", loads.size());
      int free = 0;
      for (final Carico c : loads) {
        free += c.carico().size();
      }
      turn.addProperty("truppe_libere", free);
      turn.addProperty("basi_raggiungibili", bases.size());
      turn.addProperty("basi_minacciate", threatened.size());
      turn.add("scelte", chosen);
      turn.add("scartate", left);
      turn.add("mantenuti", kept);
      turn.addProperty("ombra", !move);
      registra(
          data,
          player,
          move ? "PRESIDIO_TURNO" : "PRESIDIO_OMBRA",
          move
              ? "presidio: " + chosen.size() + " basi rinforzate, " + left.size() + " scartate"
              : "presidio (ombra, nessuna mossa): "
                  + chosen.size()
                  + " basi tenibili con le truppe libere, "
                  + left.size()
                  + " scartate",
          turn);
      s.scrivi(data.getProperties(), player.getName());
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] PRESIDIO, mossa: " + e);
    }
    return out;
  }

  /** The garrisons that stay this turn (added to {@code out}); the others are dropped. */
  private static JsonArray mantieni(
      final GameData data,
      final GamePlayer player,
      final ProTerritoryManager tm,
      final Set<GamePlayer> enemies,
      final Stato s,
      final int round,
      final Set<Unit> out) {
    final JsonArray rows = new JsonArray();
    final List<Presidio> keep = new ArrayList<>();
    for (final Presidio p : s.presidi) {
      if (p.round() >= round) {
        keep.add(p);
        continue;
      }
      final Territory t = data.getMap().getTerritoryOrNull(p.base());
      final JsonObject row = new JsonObject();
      row.addProperty("base", p.base());
      if (t == null || t.getOwner().isNull() || !player.isAllied(t.getOwner())) {
        row.addProperty("esito", "base persa");
        rows.add(row);
        continue;
      }
      final ProTerritory max = tm.getEnemyAttackOptions().getMax(t);
      final boolean threatened =
          max != null && max.getMaxUnits().stream().anyMatch(u -> enemies.contains(u.getOwner()))
              || max != null
                  && max.getMaxAmphibUnits().stream().anyMatch(u -> enemies.contains(u.getOwner()));
      final Set<String> ids = new HashSet<>(p.unita());
      final List<Unit> there =
          t.getMatches(u -> u.isOwnedBy(player) && ids.contains(u.getId().toString()));
      if (!threatened || there.isEmpty()) {
        row.addProperty("esito", there.isEmpty() ? "nessuna unita' rimasta" : "non minacciata");
        rows.add(row);
        continue;
      }
      out.addAll(there);
      s.mantenuti++;
      keep.add(
          new Presidio(p.base(), there.stream().map(u -> u.getId().toString()).toList(), round));
      row.addProperty("esito", "resta");
      row.addProperty("unita", there.size());
      rows.add(row);
    }
    // one garrison per base (the newest round)
    final Map<String, Presidio> byBase = new LinkedHashMap<>();
    for (final Presidio p : keep) {
      final Presidio old = byBase.get(p.base());
      if (old == null) {
        byBase.put(p.base(), p);
      } else {
        final List<String> ids = new ArrayList<>(old.unita());
        p.unita().stream().filter(i -> !ids.contains(i)).forEach(ids::add);
        byBase.put(
            p.base(), new Presidio(p.base(), List.copyOf(ids), Math.max(p.round(), old.round())));
      }
    }
    s.presidi.clear();
    s.presidi.addAll(byBase.values());
    return rows;
  }

  private static double valoreDi(final GamePlayer player, final Territory t, final Config cfg) {
    final Optional<TerritoryAttachment> ta = TerritoryAttachment.get(t);
    final int production = ta.map(TerritoryAttachment::getProduction).orElse(0);
    final boolean city = ta.map(a -> a.getVictoryCity() > 0 || a.isCapital()).orElse(false);
    final double stake = ProNationalObjectiveUtils.stake(player, t);
    final boolean factory = t.anyUnitsMatch(Matches.unitCanProduceUnits());
    if (stake <= 0 && !city && !factory) {
      // never a base without value (the production of a plain territory is not enough)
      return 0;
    }
    return valore(stake, production, city, cfg.valoreCitta());
  }

  /** The loads that reach a free unload zone next to {@code t} this turn (null: none). */
  private static @Nullable Base raggiungibile(
      final GameData data,
      final GamePlayer player,
      final Territory t,
      final double v,
      final List<Carico> loads) {
    final Predicate<Territory> free = SbarcoConcentrato.libera(player);
    final Set<Territory> unload =
        new LinkedHashSet<>(
            data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream()
                .filter(free)
                .sorted(Comparator.comparing(Territory::getName))
                .toList());
    if (unload.isEmpty()) {
      return null;
    }
    final List<Carico> reach = new ArrayList<>();
    final Map<Carico, Route> routes = new HashMap<>();
    for (final Carico c : loads) {
      // a load at the port: the transport alone (the troops are still on land)
      final List<Unit> units = new ArrayList<>(List.of(c.trasporto()));
      if (c.porto() == null) {
        units.addAll(c.carico());
      }
      Route best = null;
      for (final Territory z : unload) {
        final Optional<Route> r = SbarcoConcentrato.rottaVerso(data, player, c.zona(), z, units);
        if (r.isPresent()
            && r.get().getEnd().equals(z)
            && (best == null || r.get().numberOfSteps() < best.numberOfSteps())) {
          best = r.get();
        }
      }
      if (best != null) {
        reach.add(c);
        routes.put(c, best);
      }
    }
    return reach.isEmpty() ? null : new Base(t, v, reach, routes);
  }

  /** The free loads: loaded transports no lever holds, empty ones next to a port with troops. */
  private static List<Carico> carichi(
      final ProData proData, final ProOddsCalculator calc, final Set<Unit> busy) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final List<Carico> out = new ArrayList<>();
    final Map<Unit, Territory> where = new HashMap<>();
    for (final Territory x : data.getMap().getTerritories()) {
      if (x.isWater()) {
        for (final Unit u : x.getUnits()) {
          if (u.isOwnedBy(player)) {
            where.put(u, x);
          }
        }
      }
    }
    for (final Unit tr : SbarcoConcentrato.caricati(data, player)) {
      final Territory z = where.get(tr);
      if (z == null
          || busy.contains(tr)
          || !tr.getUnloaded().isEmpty()
          || tr.getTransporting().stream().anyMatch(busy::contains)) {
        continue;
      }
      out.add(new Carico(tr, z, null, List.copyOf(tr.getTransporting())));
    }
    // the ports: troops on coastal friendly land with no enemy land next to it (the guard of
    // capitals and factories keeps what they need)
    final Map<Territory, List<Unit>> ports = CatenaSbarchi.porti(data, player, busy);
    if (ports.isEmpty()) {
      return out;
    }
    CatenaSbarchi.guardia(proData, calc, ports);
    final Set<Unit> taken = new HashSet<>();
    for (final Unit tr : ForzaSbarco.trasporti(data, player)) {
      final Territory z = where.get(tr);
      if (z == null
          || busy.contains(tr)
          || tr.isTransporting()
          || !tr.getUnloaded().isEmpty()
          || tr.getMovementLeft().signum() <= 0) {
        continue;
      }
      for (final Territory port :
          data.getMap().getNeighbors(z, Matches.territoryIsLand()).stream()
              .filter(ports::containsKey)
              .sorted(Comparator.comparing(Territory::getName))
              .toList()) {
        int room = tr.getUnitAttachment().getTransportCapacity();
        final List<Unit> cargo = new ArrayList<>();
        for (final Unit u : ports.get(port)) {
          final int c = u.getUnitAttachment().getTransportCost();
          if (!taken.contains(u) && c <= room) {
            cargo.add(u);
            room -= c;
          }
        }
        if (!cargo.isEmpty()) {
          taken.addAll(cargo);
          out.add(new Carico(tr, z, port, List.copyOf(cargo)));
          break;
        }
      }
    }
    return out;
  }

  /** The Axis' best counterattack on {@code t}: units, bombarding units, main attacker. */
  private record Attacco(List<Unit> unita, List<Unit> bombardamento, String nazione) {}

  private static Attacco attacco(
      final ProTerritoryManager tm,
      final Territory t,
      final Set<GamePlayer> enemies,
      final ProData proData) {
    final ProTerritory max = tm.getEnemyAttackOptions().getMax(t);
    final Set<Unit> att = new LinkedHashSet<>();
    final List<Unit> bombard = new ArrayList<>();
    if (max != null) {
      max.getMaxUnits().stream().filter(u -> enemies.contains(u.getOwner())).forEach(att::add);
      max.getMaxAmphibUnits().stream()
          .filter(u -> enemies.contains(u.getOwner()))
          .forEach(att::add);
      max.getMaxBombardUnits().stream()
          .filter(u -> enemies.contains(u.getOwner()))
          .forEach(bombard::add);
    }
    final Map<String, Double> tuv = new HashMap<>();
    for (final Unit u : att) {
      tuv.merge(
          u.getOwner().getName(),
          (double) proData.getUnitValueMap().getInt(u.getType()),
          Double::sum);
    }
    final String nation =
        tuv.entrySet().stream()
            .max(Map.Entry.<String, Double>comparingByValue().thenComparing(Map.Entry::getKey))
            .map(Map.Entry::getKey)
            .orElse("-");
    final List<Unit> list = new ArrayList<>(att);
    list.sort(Comparator.comparing(u -> u.getId().toString()));
    bombard.sort(Comparator.comparing(u -> u.getId().toString()));
    return new Attacco(list, bombard, nation);
  }

  /**
   * The land reinforcements of the allied nations that move after {@code player} and before the
   * main attacker (land units next to it, the cargo of their loaded transports near it); their
   * planes are not counted (they are not booked).
   */
  private static List<Unit> rinforzi(
      final GameData data, final GamePlayer player, final Territory t, final String attacker) {
    final List<Unit> out = new ArrayList<>();
    final Set<String> booked = CatenaSbarchi.prenotateOra(data, player);
    for (final String n :
        CatenaSbarchi.primaDelContrattacco(
            CatenaSbarchi.ordineTurni(data),
            player.getName(),
            attacker,
            x ->
                Optional.ofNullable(data.getPlayerList().getPlayerId(x))
                    .map(p -> !p.equals(player) && player.isAllied(p))
                    .orElse(false))) {
      final GamePlayer ally = data.getPlayerList().getPlayerId(n);
      for (final Unit u : CatenaSbarchi.rinforziDi(data, ally, t)) {
        if (!Matches.unitIsAir().test(u)
            && !booked.contains(u.getId().toString())
            && !out.contains(u)) {
          out.add(u);
        }
      }
    }
    return out;
  }

  /**
   * The Axis' retake of {@code t} against the defenders there, {@code ours}, the reinforcements.
   */
  private static double ripresa(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Attacco att,
      final Collection<Unit> ours,
      final Collection<Unit> rinforzi) {
    if (att.unita().isEmpty()) {
      return 0;
    }
    final Set<Unit> def = new LinkedHashSet<>();
    t.getMatches(
            Matches.isUnitAllied(proData.getPlayer())
                .and(Matches.unitIsLand().or(Matches.unitIsAir()))
                .and(Matches.unitIsNotInfrastructure()))
        .forEach(def::add);
    def.addAll(CatenaSbarchi.prenotatePer(proData.getData(), proData.getPlayer(), t));
    def.addAll(ours);
    def.addAll(rinforzi);
    if (def.isEmpty()) {
      return 100;
    }
    return calc.calculateBattleResults(
            proData,
            t,
            new ArrayList<>(att.unita()),
            new ArrayList<>(def),
            new ArrayList<>(att.bombardamento()))
        .getWinPercentage();
  }

  /**
   * The exposure of the transports sent (pure rule {@link #scaricoAmmesso}): in each unload zone
   * the enemy's win against them and every escort that can reach the zone.
   */
  private static JsonObject esposizione(
      final ProData proData,
      final ProOddsCalculator calc,
      final ProTerritoryManager tm,
      final Set<GamePlayer> enemies,
      final Base b,
      final List<Carico> send,
      final Set<Unit> busy) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Map<Territory, List<Unit>> byZone = new LinkedHashMap<>();
    for (final Carico c : send) {
      byZone.computeIfAbsent(b.rotte().get(c).getEnd(), z -> new ArrayList<>()).add(c.trasporto());
    }
    final double soglia = IndicazioniP6.Config.get().sogliaScorta();
    double worst = 0;
    double loss = 0;
    double tuvAll = 0;
    for (final var e : byZone.entrySet()) {
      final Territory z = e.getKey();
      final List<Unit> att = ForzaSbarco.minaccia(tm, z, enemies);
      final List<Unit> def = new ArrayList<>(e.getValue());
      final Set<Unit> moving = new HashSet<>(busy);
      moving.addAll(e.getValue());
      ScortaSbarco.candidati(data, player, z, moving, Set.of()).forEach(def::addAll);
      for (final Unit u : z.getUnits()) {
        if (!def.contains(u)
            && player.isAllied(u.getOwner())
            && (Matches.unitIsSea().test(u) || Matches.unitIsAir().test(u))) {
          def.add(u);
        }
      }
      def.removeIf(
          u ->
              !Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u)
                  && !ForzaSbarco.copre(u.getUnitAttachment()));
      final double w = ForzaSbarco.vittoria(proData, calc, z, att, def);
      double tuv = 0;
      for (final Unit tr : e.getValue()) {
        tuv += proData.getUnitValueMap().getInt(tr.getType());
      }
      worst = Math.max(worst, w);
      loss += w / 100.0 * tuv;
      tuvAll += tuv;
    }
    final JsonObject o = new JsonObject();
    o.addProperty("vittoria_nemica_con_tutta_la_scorta", AlleatiR5.round1(worst));
    o.addProperty("perdita_attesa_tuv", AlleatiR5.round1(loss));
    o.addProperty("tuv_trasporti", AlleatiR5.round1(tuvAll));
    o.addProperty("ammesso", scaricoAmmesso(worst, soglia, loss, b.valore()));
    return o;
  }

  /** Loads at the port, sails to the unload zone, unloads on the base; returns the units landed. */
  private static List<Unit> esegui(
      final GameData data,
      final GamePlayer player,
      final IMoveDelegate del,
      final Base b,
      final List<Carico> send,
      final Set<Unit> out) {
    final List<Unit> landed = new ArrayList<>();
    for (final Carico c : send) {
      final Unit tr = c.trasporto();
      final Route r = b.rotte().get(c);
      List<Unit> cargo = new ArrayList<>(c.carico());
      if (c.porto() != null) {
        final List<Unit> on = new ArrayList<>();
        for (final Unit u : cargo) {
          if (c.porto().getUnits().contains(u)
              && del.performMove(
                      new MoveDescription(
                          List.of(u), new Route(c.porto(), c.zona()), Map.of(u, tr)))
                  .isEmpty()) {
            on.add(u);
          }
        }
        cargo = on;
        if (cargo.isEmpty()) {
          continue;
        }
      }
      if (r.numberOfSteps() > 0) {
        final List<Unit> all = new ArrayList<>(List.of(tr));
        all.addAll(cargo);
        if (del.performMove(new MoveDescription(all, r)).isPresent()) {
          // the troops loaded at the port stay on board: Hard decides
          continue;
        }
      }
      if (del.performMove(new MoveDescription(cargo, new Route(r.getEnd(), b.t()))).isEmpty()) {
        landed.addAll(cargo);
        out.add(tr);
        out.addAll(cargo);
      }
    }
    return landed;
  }

  private static Set<GamePlayer> nemici(final GameState data, final GamePlayer player) {
    final Set<GamePlayer> out = new LinkedHashSet<>();
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      if (!p.equals(player) && player.isAtWar(p)) {
        out.add(p);
      }
    }
    return out;
  }

  // ============================================================================== the measure

  /**
   * The round's measure for the autoplay summary: for each nation of the data its counters, its
   * land units far from the front and the owner of the watched territories. Never throws.
   */
  public static JsonObject istantanea(final GameState data) {
    final JsonObject o = new JsonObject();
    try {
      final Config cfg = Config.get();
      final JsonObject owners = new JsonObject();
      for (final String name : cfg.monitorati()) {
        final Territory t = data.getMap().getTerritoryOrNull(name);
        if (t != null) {
          owners.addProperty(name, t.getOwner().getName());
        }
      }
      o.add("proprietari", owners);
      for (final String name : cfg.nazioni()) {
        final GamePlayer p = data.getPlayerList().getPlayerId(name);
        if (p == null) {
          continue;
        }
        final JsonObject n = Stato.leggi(data.getProperties(), name).json();
        n.remove("presidi");
        n.addProperty("unita_lontane", lontane(data, p, cfg.distanzaLontane()));
        o.add(name, n);
      }
    } catch (final RuntimeException e) {
      o.addProperty("errore", e.toString());
    }
    return o;
  }

  /**
   * The nation's land units far from the front: on land more than {@code max} land steps from the
   * nearest enemy territory (or not reachable by land), outside its own starting territories and
   * the cities.
   */
  static int lontane(final GameState data, final GamePlayer player, final int max) {
    final Map<Territory, Integer> dist = new HashMap<>();
    final Deque<Territory> queue = new ArrayDeque<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater() && !t.getOwner().isNull() && player.isAtWar(t.getOwner())) {
        dist.put(t, 0);
        queue.add(t);
      }
    }
    while (!queue.isEmpty()) {
      final Territory x = queue.poll();
      final int d = dist.get(x);
      if (d >= max) {
        continue;
      }
      for (final Territory n : data.getMap().getNeighbors(x, Matches.territoryIsLand())) {
        if (!dist.containsKey(n)) {
          dist.put(n, d + 1);
          queue.add(n);
        }
      }
    }
    int out = 0;
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.isWater() || dist.containsKey(t)) {
        continue;
      }
      final Optional<TerritoryAttachment> ta = TerritoryAttachment.get(t);
      if (ta.flatMap(TerritoryAttachment::getOriginalOwner).map(player::equals).orElse(false)
          || ta.map(a -> a.getVictoryCity() > 0 || a.isCapital()).orElse(false)) {
        continue;
      }
      out +=
          t.getMatches(
                  Matches.unitIsOwnedBy(player)
                      .and(Matches.unitIsLand())
                      .and(Matches.unitIsNotInfrastructure()))
              .size();
    }
    return out;
  }

  static void registra(
      final GameState data,
      final GamePlayer player,
      final String codice,
      final String frase,
      final JsonObject row) {
    IndicazioniP6.registra(data, player, TIPO, codice, frase, row);
  }
}
