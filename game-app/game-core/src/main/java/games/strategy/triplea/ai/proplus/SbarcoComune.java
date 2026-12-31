package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * SBARCO COMUNE (24/12, Matteo), switch {@code sbarco_comune}, off, in no box, data {@value
 * #RESOURCE}: the UK moves right after the USA and before the enemy, so the USA already count the
 * British troops in their choice; with the switch the UK really brings them.
 *
 * <ol>
 *   <li><b>Combat move</b> ({@link #riserva}): the ships that cover the exposed US transports and
 *       the troops that reach the USA's landing of the round are kept out of the own landings and
 *       of Hard's attacks.
 *   <li><b>Non-combat move</b> ({@link #nonCombattimento}): the plan is made again on the board
 *       after the battles and moved, ships first.
 *   <li>The USA count the British escort against the enemy's attack on their unload zones ({@link
 *       #scortaInglese}), never against the planes that scramble in their own turn.
 * </ol>
 */
public final class SbarcoComune {
  private SbarcoComune() {}

  public static final String RESOURCE = "proplus/strategia/sbarco-comune.json";
  static final String TIPO = "sbarco_comune";

  record Config(
      String usa,
      String regnoUnito,
      int unitaMinime,
      int trasportiMinimi,
      double sogliaRischio,
      double sogliaTenuta,
      double margineConferma,
      int passiFabbrica) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = SbarcoComune.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello sbarco comune non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          v(o, "usa").getAsString(),
          v(o, "regno_unito").getAsString(),
          v(p, "unita_minime_sbarco").getAsInt(),
          v(p, "trasporti_minimi").getAsInt(),
          v(p, "soglia_rischio").getAsDouble(),
          v(p, "soglia_tenuta").getAsDouble(),
          v(p, "margine_conferma").getAsDouble(),
          v(p, "passi_fabbrica").getAsInt());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      return o.getAsJsonObject(key).get("valore");
    }
  }

  private static boolean attiva(
      @Nullable final GameState data, @Nullable final GamePlayer player, final String nation) {
    return data != null
        && player != null
        && player.getName().equals(nation)
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.SBARCO_COMUNE);
  }

  /** On, and {@code player} is the nation that joins the landing. */
  static boolean inglese(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return attiva(data, player, Config.get().regnoUnito());
  }

  /** On, and {@code player} is the nation that lands first. */
  static boolean americana(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return attiva(data, player, Config.get().usa());
  }

  // ======================================================================== pure rule

  /** A landing the UK reaches: the Axis' retake % before and after, the units that arrive. */
  record Candidato(String territorio, double prima, double dopo, int unita) {}

  /**
   * The landing to join (pure): among those that hold with the troops ({@code dopo <= soglia}),
   * first the ones that would not hold without, by the largest drop, then the most units.
   */
  static Optional<Candidato> scegli(final Collection<Candidato> cs, final double soglia) {
    return cs.stream()
        .filter(c -> c.unita() > 0 && c.dopo() <= soglia)
        .min(
            Comparator.comparing((Candidato c) -> c.prima() <= soglia)
                .thenComparingDouble(c -> c.prima() <= soglia ? 0 : c.dopo() - c.prima())
                .thenComparingInt(c -> -c.unita())
                .thenComparing(Candidato::territorio));
  }

  // ======================================================================== escort

  /** The groups of {@code uk}'s ships free to reach {@code z} (own transports are not left). */
  static List<List<Unit>> navi(
      final GameState data, final GamePlayer uk, final Territory z, final Set<Unit> busy) {
    return ScortaSbarco.candidati(data, uk, z, busy, Set.of()).stream()
        .filter(
            g -> {
              final Territory from = FronteComune.dove(data, g);
              return z.equals(from) || !FronteComune.lasciaTrasporti(g, uk, from);
            })
        .toList();
  }

  /** The British ships that can cover {@code z} in their turn (empty: switch off, not the USA). */
  static List<Unit> scortaInglese(
      final GameState data, final GamePlayer player, final Territory z) {
    if (!americana(data, player)) {
      return List.of();
    }
    final GamePlayer uk = data.getPlayerList().getPlayerId(Config.get().regnoUnito());
    if (uk == null || !player.isAllied(uk)) {
      return List.of();
    }
    final List<Unit> out = new ArrayList<>();
    navi(data, uk, z, Set.of()).forEach(out::addAll);
    return out;
  }

  // ======================================================================== plan

  /** The turn's plan: the escort by zone, the landing joined and its trips. */
  record Piano(
      Map<Territory, List<Unit>> scorta,
      @Nullable Territory bersaglio,
      List<PonteRegnoUnito.Viaggio> viaggi,
      JsonObject riga) {

    Set<Unit> unita() {
      final Set<Unit> out = new LinkedHashSet<>();
      scorta.values().forEach(out::addAll);
      for (final PonteRegnoUnito.Viaggio v : viaggi) {
        out.add(v.trasporto);
        out.addAll(v.carico);
      }
      return out;
    }
  }

  /** SCORTA CARICHI on: the empty American transports come after the British ones. */
  static boolean caricatiPrima(final GameState data, final GamePlayer player) {
    return TrasportiUsa.acceso(data, player, StrategaInterruttori.SCORTA_CARICHI);
  }

  /** No transport of {@code usa} in {@code z} has troops on board or unloaded this turn. */
  static boolean soloVuoti(final Territory z, final GamePlayer usa) {
    return z
        .getMatches(Matches.unitIsOwnedBy(usa).and(Matches.unitIsSeaTransport()))
        .stream()
        .noneMatch(Unit::isTransporting);
  }

  /** The zones with only empty American transports, at least the data's minimum. */
  static Map<Territory, Integer> zoneVuoti(final GameState data, final GamePlayer player) {
    final GamePlayer usa = data.getPlayerList().getPlayerId(Config.get().usa());
    final Map<Territory, Integer> out = new LinkedHashMap<>();
    if (usa == null || !inglese(data, player) || !caricatiPrima(data, player)) {
      return out;
    }
    for (final Territory z : data.getMap().getTerritories()) {
      if (z.isWater() && SbarcoConcentrato.libera(player).test(z)) {
        final int n =
            z.getMatches(Matches.unitIsOwnedBy(usa).and(Matches.unitIsSeaTransport())).size();
        if (n >= Config.get().trasportiMinimi() && soloVuoti(z, usa)) {
          out.put(z, n);
        }
      }
    }
    return out;
  }

  /**
   * SCORTA CARICHI, after the own transports are covered: the ships {@code left} cover the empty
   * American transports, the biggest convoy first. Returns the ships used.
   */
  static Set<Unit> copriVuoti(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Set<Unit> left) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Map<Territory, Integer> zones = zoneVuoti(data, player);
    final Set<Unit> used = new LinkedHashSet<>();
    if (zones.isEmpty() || left.isEmpty()) {
      return used;
    }
    final Set<GamePlayer> enemies = new LinkedHashSet<>();
    data.getPlayerList().getPlayers().stream().filter(player::isAtWar).forEach(enemies::add);
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(zones.keySet(), zones.keySet());
    final Set<Unit> busy = new HashSet<>();
    for (final Territory t : data.getMap().getTerritories()) {
      t.getMatches(Matches.unitIsOwnedBy(player)).stream()
          .filter(u -> !left.contains(u))
          .forEach(busy::add);
    }
    final JsonArray rows = new JsonArray();
    final List<Territory> order = new ArrayList<>(zones.keySet());
    order.sort(
        Comparator.comparingInt((Territory z) -> -zones.get(z)).thenComparing(Territory::getName));
    for (final Territory z : order) {
      final JsonObject o = new JsonObject();
      o.addProperty("zona", z.getName());
      o.addProperty("trasporti_usa", zones.get(z));
      final Map<Territory, List<Unit>> escort = new LinkedHashMap<>();
      if (copri(proData, calc, tm, enemies, z, List.of(), escort, busy, o)) {
        used.addAll(SbarcoConcentrato.muovi(data, player, del, escort.get(z), z));
      }
      rows.add(o);
    }
    final JsonObject row = new JsonObject();
    row.add("zone", rows);
    row.add("navi", TrasportiProtetti.perTipo(List.copyOf(used)));
    IndicazioniP6.registra(
        data,
        player,
        TIPO,
        "SCORTA_VUOTI_DOPO",
        "trasporti USA vuoti coperti con le navi rimaste dopo i trasporti inglesi",
        row);
    return used;
  }

  /** An enemy factory within {@code steps} land moves of {@code t}: the troops have work there. */
  private static boolean versoFabbrica(
      final GameState data, final GamePlayer player, final Territory t, final int steps) {
    return data.getMap().getNeighbors(t, steps, Matches.territoryIsLand()).stream()
        .anyMatch(
            x ->
                Matches.isTerritoryEnemy(player).test(x)
                    && ProMatches.territoryHasInfraFactoryAndIsLand().test(x));
  }

  /** {@code confermato}: the landing kept in the combat move, with the confirmation margin. */
  static Piano piano(
      final ProData proData, final ProOddsCalculator calc, @Nullable final String confermato) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Config c = Config.get();
    final JsonObject row = new JsonObject();
    final Map<Territory, List<Unit>> escort = new LinkedHashMap<>();
    final Map<String, Integer> landed =
        IndicazioniP7.sbarchi(
            RegistroDecisioni.righe(data), c.usa(), data.getSequence().getRound(), c.unitaMinime());
    final List<Territory> targets = new ArrayList<>();
    for (final String name : landed.keySet()) {
      final Territory t = data.getMap().getTerritoryOrNull(name);
      if (t != null
          && !t.getOwner().isNull()
          && (t.isOwnedBy(player) || player.isAllied(t.getOwner()))) {
        targets.add(t);
      }
    }
    row.addProperty("sbarchi_usa", targets.size());
    final Set<GamePlayer> enemies = new LinkedHashSet<>();
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      if (player.isAtWar(p)) {
        enemies.add(p);
      }
    }
    // 1. the ships: the zones with US transports, first those next to a landing
    final GamePlayer usa = data.getPlayerList().getPlayerId(c.usa());
    final Map<Territory, Integer> convoys = new LinkedHashMap<>();
    for (final Territory z : data.getMap().getTerritories()) {
      if (z.isWater() && usa != null) {
        final int n =
            z.getMatches(Matches.unitIsOwnedBy(usa).and(Matches.unitIsSeaTransport())).size();
        if (n >= c.trasportiMinimi()) {
          convoys.put(z, n);
        }
      }
    }
    final Set<Territory> zones = new LinkedHashSet<>(convoys.keySet());
    targets.forEach(t -> zones.addAll(data.getMap().getNeighbors(t, Matches.territoryIsWater())));
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    if (!zones.isEmpty()) {
      // only the zones without enemies are cleared: the ships of a cleared zone are not counted
      final Set<Territory> cleared = new LinkedHashSet<>(zones);
      cleared.removeIf(SbarcoConcentrato.libera(player).negate());
      tm.populateEnemyAttackOptionsOfEveryEnemy(cleared, zones);
    }
    final Set<Unit> busy = new HashSet<>();
    final JsonArray zj = new JsonArray();
    final List<Territory> order = new ArrayList<>(convoys.keySet());
    order.sort(
        Comparator.comparing(
                (Territory z) ->
                    targets.stream().noneMatch(t -> data.getMap().getNeighbors(z).contains(t)))
            .thenComparingInt(z -> -convoys.get(z))
            .thenComparing(Territory::getName));
    final boolean loadedFirst = caricatiPrima(data, player);
    for (final Territory z : order) {
      final JsonObject o = new JsonObject();
      o.addProperty("zona", z.getName());
      o.addProperty("trasporti_usa", convoys.get(z));
      if (loadedFirst
          && usa != null
          && soloVuoti(z, usa)
          && targets.stream().noneMatch(t -> data.getMap().getNeighbors(z).contains(t))) {
        // SCORTA CARICHI: after the own transports, with the ships that are left
        o.addProperty("rinviata_vuoti", true);
        zj.add(o);
        continue;
      }
      copri(proData, calc, tm, enemies, z, List.of(), escort, busy, o);
      zj.add(o);
    }
    row.add("zone", zj);
    // 2. the troops: every landing of the round they reach, with the escort above or a new one
    final List<Candidato> cs = new ArrayList<>();
    final Map<String, List<PonteRegnoUnito.Viaggio>> trips = new LinkedHashMap<>();
    final Map<String, Map<Territory, List<Unit>>> escorts = new LinkedHashMap<>();
    final JsonArray cj = new JsonArray();
    for (final Territory t : targets) {
      final JsonObject o = new JsonObject();
      o.addProperty("territorio", t.getName());
      o.addProperty("unita_usa", landed.get(t.getName()));
      cj.add(o);
      final Map<Territory, List<Unit>> mine = new LinkedHashMap<>(escort);
      final List<PonteRegnoUnito.Viaggio> go =
          viaggi(proData, calc, tm, enemies, t, o, mine, busy, c.sogliaRischio());
      if (go == null) {
        o.addProperty("stato", "non_raggiunto");
        continue;
      }
      if (go.isEmpty()) {
        o.addProperty("stato", "esposti");
        continue;
      }
      final List<Unit> cargo = new ArrayList<>();
      go.forEach(v -> cargo.addAll(v.carico));
      final double[] win = PonteConcentrato.contrattacco(proData, calc, t, cargo, enemies, o);
      final double limit =
          c.sogliaTenuta() + (t.getName().equals(confermato) ? c.margineConferma() : 0);
      if (win[0] <= c.sogliaTenuta()
          && !versoFabbrica(data, player, t, c.passiFabbrica())
          && !t.getName().equals(confermato)) {
        // safe without the troops and nothing to attack from there
        o.addProperty("stato", "gia_sicuro_lontano");
        continue;
      }
      o.addProperty("stato", win[1] <= limit ? "regge" : "non_regge");
      if (win[1] > limit) {
        continue;
      }
      cs.add(new Candidato(t.getName(), win[0], win[1], cargo.size()));
      trips.put(t.getName(), go);
      escorts.put(t.getName(), mine);
    }
    row.add("candidati", cj);
    final Optional<Candidato> best =
        scegli(cs, c.sogliaTenuta() + (confermato == null ? 0 : c.margineConferma()));
    if (best.isEmpty()) {
      return new Piano(escort, null, List.of(), row);
    }
    final String name = best.get().territorio();
    row.addProperty("bersaglio", name);
    row.addProperty("unita_previste", best.get().unita());
    return new Piano(
        escorts.get(name), data.getMap().getTerritoryOrNull(name), trips.get(name), row);
  }

  /**
   * The trips to {@code t} (null: none reaches); if every one is exposed, the ships that cover the
   * zones tried are added to {@code escort} and the trips are planned once more.
   */
  static @Nullable List<PonteRegnoUnito.Viaggio> viaggi(
      final ProData proData,
      final ProOddsCalculator calc,
      final ProTerritoryManager tm,
      final Set<GamePlayer> enemies,
      final Territory t,
      final JsonObject o,
      final Map<Territory, List<Unit>> escort,
      final Set<Unit> busy,
      final double sogliaRischio) {
    final GameData data = proData.getData();
    final List<PonteRegnoUnito.Viaggio> go =
        PonteConcentrato.piano(proData, calc, t, o, escort, sogliaRischio);
    if (go == null || !go.isEmpty()) {
      return go;
    }
    final Set<Unit> used = new HashSet<>(busy);
    final List<Unit> own = ForzaSbarco.trasporti(data, proData.getPlayer());
    boolean covered = false;
    for (final JsonElement e : o.getAsJsonArray("zone").deepCopy()) {
      final JsonObject x = e.getAsJsonObject();
      final Territory z = data.getMap().getTerritoryOrNull(x.get("zona").getAsString());
      final int n = Math.min(own.size(), x.get("trasporti").getAsInt());
      covered |=
          copri(proData, calc, tm, enemies, z, own.subList(0, n), escort, used, new JsonObject());
    }
    return covered ? PonteConcentrato.piano(proData, calc, t, o, escort, sogliaRischio) : go;
  }

  /**
   * The smallest British escort that covers {@code z} (with {@code extra} own transports there),
   * added to {@code escort} and {@code busy}; whether one was found.
   */
  private static boolean copri(
      final ProData proData,
      final ProOddsCalculator calc,
      final ProTerritoryManager tm,
      final Set<GamePlayer> enemies,
      final Territory z,
      final List<Unit> extra,
      final Map<Territory, List<Unit>> escort,
      final Set<Unit> busy,
      final JsonObject o) {
    final GamePlayer player = proData.getPlayer();
    final Config c = Config.get();
    final List<Unit> att = ForzaSbarco.minaccia(tm, z, enemies);
    final List<List<Unit>> groups = navi(proData.getData(), player, z, busy);
    final Set<Unit> mobile = new HashSet<>();
    groups.forEach(mobile::addAll);
    final List<Unit> base = new ArrayList<>(extra);
    for (final Unit u : z.getUnits()) {
      if (!base.contains(u)
          && !mobile.contains(u)
          && player.isAllied(u.getOwner())
          && (Matches.unitIsSea().test(u) || Matches.unitIsAir().test(u))
          && (Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u)
              || ForzaSbarco.copre(u.getUnitAttachment()))) {
        base.add(u);
      }
    }
    escort.getOrDefault(z, List.of()).stream().filter(u -> !base.contains(u)).forEach(base::add);
    final ScortaSbarco.Scelta s =
        ScortaSbarco.scortaMinima(
            groups.stream().map(g -> (double) PonteRegnoUnito.tuv(proData, g)).toList(),
            idx -> {
              final List<Unit> def = new ArrayList<>(base);
              idx.forEach(i -> def.addAll(groups.get(i)));
              return ForzaSbarco.vittoria(proData, calc, z, att, def);
            },
            c.sogliaRischio());
    final List<Unit> chosen = new ArrayList<>();
    s.scelti().forEach(i -> chosen.addAll(groups.get(i)));
    o.addProperty("minaccia_tuv", PonteRegnoUnito.tuv(proData, att));
    o.addProperty("vittoria_nemica_prima", AlleatiR5.round1(s.prima()));
    o.addProperty("vittoria_nemica_con_tutte", AlleatiR5.round1(s.conTutti()));
    o.addProperty("scorta_basta", s.basta());
    o.add("scorta", TrasportiProtetti.perTipo(chosen));
    if (chosen.isEmpty()) {
      return false;
    }
    final List<Unit> all = new ArrayList<>(escort.getOrDefault(z, List.of()));
    all.addAll(chosen);
    escort.put(z, all);
    busy.addAll(chosen);
    return true;
  }

  // ======================================================================== moves

  /**
   * The UK's combat move, before its landings: the units of the plan, kept in {@code st} too. Empty
   * with the switch off. Never throws.
   */
  static Set<Unit> riserva(
      final ProData proData, final ProOddsCalculator calc, final SbarcoConcentrato.Stato st) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!inglese(data, player)) {
      return Set.of();
    }
    try {
      st.inizio(data.getSequence().getRound());
      final Piano p = piano(proData, calc, null);
      st.sbarcoComune = p.bersaglio() == null ? null : p.bersaglio().getName();
      final Set<Unit> units = p.unita();
      st.comuni.clear();
      units.forEach(u -> st.comuni.add(u.getId().toString()));
      if (!units.isEmpty()) {
        p.riga().addProperty("unita_riservate", units.size());
        IndicazioniP6.registra(
            data,
            player,
            TIPO,
            "SBARCO_COMUNE_RISERVA",
            "truppe e navi tenute per lo sbarco USA del round",
            p.riga());
      }
      return units;
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] SBARCO COMUNE, riserva: " + e);
      st.comuni.clear();
      return Set.of();
    }
  }

  /** The troops kept in the combat move for the ally's landing, by place. */
  static Map<Territory, List<Unit>> arrivi(
      final GameData data, final GamePlayer player, final SbarcoConcentrato.Stato st) {
    if (st.sbarcoComune == null || st.round != data.getSequence().getRound()) {
      return Map.of();
    }
    final Territory t = data.getMap().getTerritoryOrNull(st.sbarcoComune);
    final List<Unit> out = new ArrayList<>();
    for (final Territory x : data.getMap().getTerritories()) {
      if (!x.equals(t)) {
        out.addAll(
            x.getMatches(
                u ->
                    u.isOwnedBy(player)
                        && Matches.unitIsLand().test(u)
                        && st.comuni.contains(u.getId().toString())));
      }
    }
    return Map.of(t, out);
  }

  /** The UK's non-combat move: the escort, then the troops. Returns the units moved. */
  static Set<Unit> nonCombattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final SbarcoConcentrato.Stato st) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> done = new LinkedHashSet<>();
    final Set<String> kept = new HashSet<>(st.comuni);
    st.comuni.clear();
    try {
      final Piano p = piano(proData, calc, st.sbarcoComune);
      int ships = 0;
      for (final var e : p.scorta().entrySet()) {
        final List<Unit> there =
            SbarcoConcentrato.muovi(data, player, del, e.getValue(), e.getKey());
        done.addAll(there);
        ships += (int) there.stream().filter(Matches.unitIsSea()).count();
      }
      int ashore = 0;
      if (p.bersaglio() != null) {
        for (final PonteRegnoUnito.Viaggio v : p.viaggi()) {
          // TIENI TESTA: the garrisons and their reinforcements are not taken
          if (st.rete.tenuta.contains(v.trasporto.getId().toString())
              || v.carico.stream().anyMatch(u -> st.rete.tenuta.contains(u.getId().toString()))) {
            continue;
          }
          final int n = PonteRegnoUnito.esegui(del, v, p.bersaglio());
          if (n > 0) {
            ashore += n;
            done.add(v.trasporto);
            done.addAll(v.carico);
          }
        }
      }
      p.riga().addProperty("navi_di_scorta", ships);
      p.riga().addProperty("unita_mandate", ashore);
      if (!done.isEmpty() || !p.riga().getAsJsonArray("candidati").isEmpty()) {
        IndicazioniP6.registra(
            data,
            player,
            TIPO,
            done.isEmpty() ? "SBARCO_COMUNE_NESSUNO" : "SBARCO_COMUNE_ESEGUITO",
            done.isEmpty()
                ? "nessuna truppa o nave inglese raggiunge lo sbarco USA in sicurezza"
                : "navi e truppe inglesi sullo sbarco USA del round",
            p.riga());
      }
    } finally {
      done.forEach(u -> st.comuni.add(u.getId().toString()));
      // the loaded transports kept and not used gather with the rest of the force
      for (final Unit tr : SbarcoConcentrato.caricati(data, player)) {
        final String id = tr.getId().toString();
        if (kept.contains(id) && !done.contains(tr)) {
          st.aBordo.add(id);
        }
      }
    }
    return done;
  }
}
