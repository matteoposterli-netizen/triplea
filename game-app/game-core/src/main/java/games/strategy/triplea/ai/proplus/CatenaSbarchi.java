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
import games.strategy.triplea.Constants;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.ai.pro.data.ProPurchaseOption;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * Step CATENA DI SBARCHI (17/12), switches {@link StrategaInterruttori#CATENA_SBARCHI} (light
 * inertia) and {@link StrategaInterruttori#CATENA_FORTE} (strong inertia), data {@value #RESOURCE},
 * default off, on top of {@link ReteSbarchi} for the nations of the data:
 *
 * <ol>
 *   <li>A sector (an important enemy target reachable by sea + the land within {@code
 *       distanza_settore}) chosen by the AI each round with a score (value x the Axis' weakness x
 *       closeness to a base), kept with inertia (stay bonus growing with the held nodes, minimum
 *       duration) unless a forced exit (base lost, sector closed after real failed attempts, target
 *       taken, emergency). Saved in the game ({@value #KEY} + alliance).
 *   <li>Landings, waits and gathering of {@link SbarcoConcentrato} only in the sector.
 *   <li>Shuttle: empty transports load the troops at home or at a base (capital and factories
 *       guarded) and leave toward the sector; the others go back toward the port with troops.
 *   <li>Purchase orders sized on the transports (transports if troops pile up, troops if there is
 *       room), at most {@code quota_pu_max}% of the turn's PUs.
 *   <li>The network's stall = real failed attempts, not the historical maximum.
 * </ol>
 *
 * Every decision goes to the register (type {@value #TIPO}).
 */
public final class CatenaSbarchi {
  private CatenaSbarchi() {}

  public static final String RESOURCE = "proplus/strategia/catena-sbarchi.json";
  public static final String KEY = "Pro+ catena sbarchi: ";
  static final String TIPO = "catena_sbarchi";

  record Inerzia(double bonusPct, int durataMinima) {}

  record Config(
      boolean diDefault,
      List<String> nazioni,
      Inerzia leggera,
      Inerzia forte,
      double bonusPerNodo,
      double bonusMassimo,
      int tentativiChiusura,
      int tentativiStallo,
      int distanzaSettore,
      double pesoDistanza2,
      double sogliaEmergenza,
      double forzaMinima,
      int trasportiMaxTurno,
      int truppeMaxTurno,
      double quotaPuMax,
      int turniScortaPatria,
      int raggioSpola) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = CatenaSbarchi.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello step CATENA DI SBARCHI non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final List<String> nations = new ArrayList<>();
      v(o, "nazioni").getAsJsonArray().forEach(e -> nations.add(e.getAsString()));
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          v(o, "acceso_di_default").getAsBoolean(),
          List.copyOf(nations),
          inerzia(v(p, "inerzia_leggera").getAsJsonObject()),
          inerzia(v(p, "inerzia_forte").getAsJsonObject()),
          v(p, "bonus_per_nodo_pct").getAsDouble(),
          v(p, "bonus_massimo_pct").getAsDouble(),
          v(p, "tentativi_chiusura").getAsInt(),
          v(p, "tentativi_stallo").getAsInt(),
          v(p, "distanza_settore").getAsInt(),
          v(p, "peso_distanza_2").getAsDouble(),
          v(p, "soglia_emergenza").getAsDouble(),
          v(p, "forza_minima").getAsDouble(),
          v(p, "trasporti_max_turno").getAsInt(),
          v(p, "truppe_max_turno").getAsInt(),
          v(p, "quota_pu_max").getAsDouble(),
          v(p, "turni_scorta_patria").getAsInt(),
          v(p, "raggio_spola").getAsInt());
    }

    private static Inerzia inerzia(final JsonObject o) {
      return new Inerzia(o.get("bonus_pct").getAsDouble(), o.get("durata_minima").getAsInt());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      final JsonElement e = o.get(key);
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  // ============================================================================== activation

  /** On for {@code player}: the network on, the switch on, a nation of the data. */
  static boolean attiva(final GameState data, @Nullable final GamePlayer player) {
    if (player == null || data == null || !Config.get().nazioni().contains(player.getName())) {
      return false;
    }
    return ReteSbarchi.attiva(data, player)
        && ProPlusSettings.allianceOf(data, player)
            .map(a -> StrategaInterruttori.CATENA_SBARCHI.acceso(data.getProperties(), a))
            .orElse(false);
  }

  static Inerzia inerzia(final GameState data, final GamePlayer player) {
    final boolean strong =
        ProPlusSettings.allianceOf(data, player)
            .map(a -> StrategaInterruttori.CATENA_FORTE.acceso(data.getProperties(), a))
            .orElse(false);
    return strong ? Config.get().forte() : Config.get().leggera();
  }

  // ============================================================================== the state

  /** The alliance's chain, saved in the game as JSON (strings only). */
  static final class Stato {
    int round = -1;
    @Nullable String settore;
    @Nullable String base;
    int dalRound = -1;
    int falliti;
    int cambi;
    int vuoto = -1;
    final List<String[]> sbarchi = new ArrayList<>();

    static Stato leggi(final GameProperties props, final String alliance) {
      final Stato s = new Stato();
      if (!(props.get(KEY + alliance) instanceof String json) || json.isBlank()) {
        return s;
      }
      try {
        final JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        s.round = o.get("round").getAsInt();
        s.settore = o.has("settore") ? o.get("settore").getAsString() : null;
        s.base = o.has("base") ? o.get("base").getAsString() : null;
        s.dalRound = o.get("dal_round").getAsInt();
        s.falliti = o.get("falliti").getAsInt();
        s.cambi = o.get("cambi").getAsInt();
        s.vuoto = o.get("vuoto").getAsInt();
        for (final JsonElement e : o.getAsJsonArray("sbarchi")) {
          final JsonObject x = e.getAsJsonObject();
          s.sbarchi.add(
              new String[] {x.get("territorio").getAsString(), x.get("round").getAsString()});
        }
      } catch (final RuntimeException e) {
        ProLogger.warn("[Pro+] CATENA: stato non leggibile, si riparte: " + e);
        return new Stato();
      }
      return s;
    }

    JsonObject json() {
      final JsonObject o = new JsonObject();
      o.addProperty("round", round);
      if (settore != null) {
        o.addProperty("settore", settore);
      }
      if (base != null) {
        o.addProperty("base", base);
      }
      o.addProperty("dal_round", dalRound);
      o.addProperty("falliti", falliti);
      o.addProperty("cambi", cambi);
      o.addProperty("vuoto", vuoto);
      final JsonArray a = new JsonArray();
      for (final String[] x : sbarchi) {
        final JsonObject j = new JsonObject();
        j.addProperty("territorio", x[0]);
        j.addProperty("round", Integer.parseInt(x[1]));
        a.add(j);
      }
      o.add("sbarchi", a);
      return o;
    }

    void scrivi(final GameProperties props, final String alliance) {
      props.set(KEY + alliance, (Serializable) null);
      props.set(KEY + alliance, json().toString());
    }
  }

  private static Optional<String> alleanza(final GameState data, final GamePlayer player) {
    return ProPlusSettings.allianceOf(data, player);
  }

  private static Stato stato(final GameState data, final GamePlayer player) {
    return alleanza(data, player)
        .map(a -> Stato.leggi(data.getProperties(), a))
        .orElseGet(Stato::new);
  }

  private static void salva(final GameState data, final GamePlayer player, final Stato s) {
    alleanza(data, player).ifPresent(a -> s.scrivi(data.getProperties(), a));
  }

  // ============================================================================== pure rules

  /** The stay bonus (pure): base + per held node, capped. */
  static double bonus(final double basePct, final int nodi, final Config cfg) {
    return Math.min(cfg.bonusMassimo(), basePct + cfg.bonusPerNodo() * nodi);
  }

  /** A sector's score (pure): value x weakness x closeness. */
  static double punteggio(
      final double valore,
      final double nostra,
      final double asse,
      final int distanzaBase,
      final double forzaMinima) {
    final double ours = Math.max(forzaMinima, nostra);
    return valore * (ours / (ours + Math.max(0, asse))) / (1.0 + Math.max(0, distanzaBase));
  }

  /** Why the current sector may be left this round. */
  enum Uscita {
    NESSUNA,
    PRIMA_SCELTA,
    BASE_PERSA,
    SETTORE_CHIUSO,
    BERSAGLIO_PRESO,
    EMERGENZA
  }

  /**
   * The choice (pure): with a forced exit the best (the closed sector excluded by the caller); in
   * the minimum duration the current; else another only if it beats the current by the bonus.
   */
  static String scegli(
      @Nullable final String attuale,
      final Map<String, Double> punteggi,
      final Uscita uscita,
      final int roundNelSettore,
      final int durataMinima,
      final double bonusPct) {
    final Optional<String> best =
        punteggi.entrySet().stream()
            .max(
                Map.Entry.<String, Double>comparingByValue()
                    .thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
            .map(Map.Entry::getKey);
    if (best.isEmpty()) {
      return attuale;
    }
    if (attuale == null || !punteggi.containsKey(attuale) || uscita != Uscita.NESSUNA) {
      if (uscita == Uscita.EMERGENZA && attuale != null && punteggi.containsKey(attuale)) {
        // the emergency skips the minimum duration only: the bonus still holds
        return punteggi.get(best.get()) > punteggi.get(attuale) * (1 + bonusPct / 100.0)
            ? best.get()
            : attuale;
      }
      return best.get();
    }
    if (roundNelSettore < durataMinima) {
      return attuale;
    }
    return punteggi.get(best.get()) > punteggi.get(attuale) * (1 + bonusPct / 100.0)
        ? best.get()
        : attuale;
  }

  // ============================================================================== the map

  /** The sector's land: the anchor and the land within distanza_settore. */
  static Map<Territory, Integer> area(final GameState data, final Territory anchor) {
    return ReteSbarchi.distanzeTerra(data, anchor, Config.get().distanzaSettore());
  }

  /** The sector's unload zones: sea zones next to its land within 1 of the anchor. */
  private static Set<Territory> zoneSettore(final GameState data, final Territory anchor) {
    final Set<Territory> out = new LinkedHashSet<>();
    for (final var e : area(data, anchor).entrySet()) {
      out.addAll(data.getMap().getNeighbors(e.getKey(), Matches.territoryIsWater()));
    }
    return out;
  }

  /** The anchors: important valid targets with a sea zone next to their sector's land. */
  static List<Territory> ancore(final GameState data, final GamePlayer player) {
    return ReteSbarchi.bersagliImportanti(data, player).stream()
        .filter(t -> !zoneSettore(data, t).isEmpty())
        .toList();
  }

  /** {@code t} is in the current sector of {@code player}'s alliance (true without a sector). */
  static boolean nelSettore(final GameState data, final GamePlayer player, final String t) {
    final Stato s = stato(data, player);
    if (s.settore == null) {
      return true;
    }
    final Territory anchor = data.getMap().getTerritoryOrNull(s.settore);
    final Territory x = data.getMap().getTerritoryOrNull(t);
    return anchor == null || x == null || area(data, anchor).containsKey(x);
  }

  /** The memorized sector (its anchor), if any. */
  static Optional<String> settore(final GameState data, final GamePlayer player) {
    return Optional.ofNullable(stato(data, player).settore);
  }

  /** The stall of the network with the chain: real failed attempts. */
  static boolean stallo(final GameState data, final GamePlayer player) {
    return stato(data, player).falliti >= Config.get().tentativiStallo();
  }

  /** Bases: coastal land of a chain nation, its own from the start, not next to an enemy. */
  private static List<Territory> basi(final GameState data, final GamePlayer player) {
    final Set<String> nations = new HashSet<>(Config.get().nazioni());
    final List<Territory> out = new ArrayList<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.isWater()
          || t.getOwner().isNull()
          || !nations.contains(t.getOwner().getName())
          || !player.isAllied(t.getOwner())
          || data.getMap().getNeighbors(t, Matches.territoryIsWater()).isEmpty()
          || !TerritoryAttachment.get(t)
              .flatMap(TerritoryAttachment::getOriginalOwner)
              .map(o -> nations.contains(o.getName()))
              .orElse(false)
          || data.getMap().getNeighbors(t, Matches.territoryIsLand()).stream()
              .anyMatch(n -> SbarcoConcentrato.bersaglioValido(player, n))) {
        continue;
      }
      out.add(t);
    }
    out.sort(Comparator.comparing(Territory::getName));
    return out;
  }

  /** The land TUV of {@code who} in the sector, weighted by the distance from the anchor. */
  private static double forza(
      final ProData proData, final Map<Territory, Integer> area, final Predicate<Unit> who) {
    final Config cfg = Config.get();
    double out = 0;
    for (final var e : area.entrySet()) {
      final double w = e.getValue() <= 1 ? 1.0 : cfg.pesoDistanza2();
      for (final Unit u : e.getKey().getUnits()) {
        if (Matches.unitIsLand().test(u)
            && Matches.unitIsNotInfrastructure().test(u)
            && who.test(u)) {
          out += proData.getUnitValueMap().getInt(u.getType()) * w;
        }
      }
    }
    return out;
  }

  /**
   * The force the chain nations can ship: their land units on board or in land with no enemy land
   * next to it.
   */
  private static double forzaSpedibile(final ProData proData, final GamePlayer player) {
    final GameState data = proData.getData();
    final Set<String> nations = new HashSet<>(Config.get().nazioni());
    double out = 0;
    for (final Territory t : data.getMap().getTerritories()) {
      final boolean ok =
          t.isWater()
              || data.getMap().getNeighbors(t, Matches.territoryIsLand()).stream()
                  .noneMatch(n -> SbarcoConcentrato.bersaglioValido(player, n));
      if (!ok) {
        continue;
      }
      for (final Unit u : t.getUnits()) {
        if (nations.contains(u.getOwner().getName())
            && Matches.unitIsLand().test(u)
            && Matches.unitIsNotInfrastructure().test(u)) {
          out += proData.getUnitValueMap().getInt(u.getType());
        }
      }
    }
    return out;
  }

  /** Held nodes: land of the sector held by the alliance that an enemy held at the start. */
  static int nodi(final GameState data, final GamePlayer player, final Territory anchor) {
    int n = 0;
    for (final Territory t : area(data, anchor).keySet()) {
      if (t.getOwner().isNull() || !player.isAllied(t.getOwner())) {
        continue;
      }
      if (TerritoryAttachment.get(t)
          .flatMap(TerritoryAttachment::getOriginalOwner)
          .map(player::isAtWar)
          .orElse(false)) {
        n++;
      }
    }
    return n;
  }

  // ============================================================================== the round

  /**
   * At the purchase of a chain nation (real board): the first one of the round evaluates last
   * round's attempts and chooses the sector. Never throws.
   */
  static void inizioTurno(final ProData proData, final ProOddsCalculator calc) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      if (!attiva(data, player)) {
        return;
      }
      final int round = data.getSequence().getRound();
      final Stato s = stato(data, player);
      // once per round; again for the next nation if the first one had no sector (not at war)
      if (s.round == round && s.settore != null) {
        return;
      }
      decidi(proData, calc, s, round, s.round != round);
      salva(data, player, s);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, inizio del round: " + e);
    }
  }

  private static void decidi(
      final ProData proData,
      final ProOddsCalculator calc,
      final Stato s,
      final int round,
      final boolean attempts) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Config cfg = Config.get();
    final Inerzia in = inerzia(data, player);
    final JsonObject row = new JsonObject();
    // 1. last round's attempts
    final List<String> landed = new ArrayList<>();
    for (final String[] x : s.sbarchi) {
      if (Integer.parseInt(x[1]) == round - 1) {
        landed.add(x[0]);
      }
    }
    String attempt = "nessuno";
    if (!attempts) {
      attempt = "gia' valutato nel round";
    } else if (!landed.isEmpty()) {
      final boolean held =
          landed.stream()
              .map(data.getMap()::getTerritoryOrNull)
              .anyMatch(t -> t != null && !t.getOwner().isNull() && player.isAllied(t.getOwner()));
      if (held) {
        s.falliti = 0;
        attempt = "riuscito";
      } else {
        s.falliti++;
        attempt = "fallito: sbarchi ripresi dall'Asse";
      }
    } else if (s.vuoto == round - 1) {
      s.falliti++;
      attempt = "fallito: forza in portata senza sbarco tenibile";
    }
    s.sbarchi.removeIf(x -> Integer.parseInt(x[1]) < round - 1);
    final JsonArray lj = new JsonArray();
    landed.forEach(lj::add);
    row.add("sbarchi_round_prima", lj);
    row.addProperty("tentativo", attempt);
    // 2. forced exits
    final Territory current =
        s.settore == null ? null : data.getMap().getTerritoryOrNull(s.settore);
    Uscita exit = Uscita.NESSUNA;
    String closed = null;
    if (current == null) {
      exit = Uscita.PRIMA_SCELTA;
    } else if (player.isAllied(current.getOwner())) {
      exit = Uscita.BERSAGLIO_PRESO;
    } else if (s.base != null
        && Optional.ofNullable(data.getMap().getTerritoryOrNull(s.base))
            .map(b -> b.getOwner().isNull() || !player.isAllied(b.getOwner()))
            .orElse(false)) {
      exit = Uscita.BASE_PERSA;
    } else if (s.falliti >= cfg.tentativiChiusura()) {
      exit = Uscita.SETTORE_CHIUSO;
      closed = current.getName();
    } else {
      final String emergency = emergenza(proData, calc, row);
      if (emergency != null) {
        exit = Uscita.EMERGENZA;
        row.addProperty("emergenza", emergency);
      }
    }
    // 3. the scores
    final List<Territory> bases = basi(data, player);
    final Map<Territory, Map<Territory, Integer>> baseDist = new LinkedHashMap<>();
    for (final Territory b : bases) {
      baseDist.put(
          b,
          ForzaSbarco.distanze(
              data, data.getMap().getNeighbors(b, Matches.territoryIsWater()), 14));
    }
    final double ours = forzaSpedibile(proData, player);
    final Map<String, Double> scores = new LinkedHashMap<>();
    final Map<String, String> baseOf = new HashMap<>();
    final JsonArray table = new JsonArray();
    for (final Territory a : ancore(data, player)) {
      final Map<Territory, Integer> ar = area(data, a);
      final double value = ReteSbarchi.valoreRaduno(proData, a);
      final double axis = forza(proData, ar, u -> player.isAtWar(u.getOwner()));
      final Map<Territory, Integer> friendly = new LinkedHashMap<>();
      ar.forEach(
          (t, d) -> {
            if (!t.getOwner().isNull() && player.isAllied(t.getOwner())) {
              friendly.put(t, d);
            }
          });
      final double local = forza(proData, friendly, u -> player.isAllied(u.getOwner()));
      int dist = 99;
      String base = null;
      final Set<Territory> zones = zoneSettore(data, a);
      for (final var e : baseDist.entrySet()) {
        for (final Territory z : zones) {
          final Integer d = e.getValue().get(z);
          if (d != null && d < dist) {
            dist = d;
            base = e.getKey().getName();
          }
        }
      }
      if (base == null) {
        continue;
      }
      final double sc = punteggio(value, ours + local, axis, dist, cfg.forzaMinima());
      if (a.getName().equals(closed)) {
        continue;
      }
      scores.put(a.getName(), sc);
      baseOf.put(a.getName(), base);
      final JsonObject j = new JsonObject();
      j.addProperty("settore", a.getName());
      j.addProperty("punteggio", AlleatiR5.round1(sc));
      j.addProperty("valore", AlleatiR5.round1(value));
      j.addProperty("forza_nostra", AlleatiR5.round1(ours + local));
      j.addProperty("forza_asse", AlleatiR5.round1(axis));
      j.addProperty("base", base);
      j.addProperty("distanza_base", dist);
      table.add(j);
    }
    final int held = current == null ? 0 : nodi(data, player, current);
    final double bonus = bonus(in.bonusPct(), held, cfg);
    final int inSector = s.dalRound < 0 ? 0 : round - s.dalRound;
    final String chosen = scegli(s.settore, scores, exit, inSector, in.durataMinima(), bonus);
    final boolean changed = chosen != null && !chosen.equals(s.settore);
    final String before = s.settore;
    if (changed) {
      if (before != null) {
        s.cambi++;
      }
      s.settore = chosen;
      s.dalRound = round;
      s.falliti = 0;
    }
    if (chosen != null) {
      s.base = baseOf.getOrDefault(chosen, s.base);
    }
    s.round = round;
    // the table: the best 5
    final List<JsonObject> rows = new ArrayList<>();
    table.forEach(e -> rows.add(e.getAsJsonObject()));
    rows.sort(Comparator.comparingDouble((JsonObject o) -> -o.get("punteggio").getAsDouble()));
    final JsonArray top = new JsonArray();
    rows.stream().limit(5).forEach(top::add);
    row.add("punteggi", top);
    row.addProperty("settore", s.settore == null ? "-" : s.settore);
    row.addProperty("settore_prima", before == null ? "-" : before);
    row.addProperty("cambio", changed && before != null);
    row.addProperty("uscita", exit.name());
    row.addProperty("base", s.base == null ? "-" : s.base);
    row.addProperty("dal_round", s.dalRound);
    row.addProperty("round_nel_settore", s.dalRound < 0 ? 0 : round - s.dalRound);
    row.addProperty("nodi_tenuti", held);
    row.addProperty("bonus_pct", bonus);
    row.addProperty("durata_minima", in.durataMinima());
    row.addProperty("variante", in == cfg.forte() ? "forte" : "leggera");
    row.addProperty("tentativi_falliti", s.falliti);
    row.addProperty("cambi", s.cambi);
    registra(
        data,
        player,
        changed ? (before == null ? "CATENA_SCELTA" : "CATENA_CAMBIO") : "CATENA_STATO",
        changed
            ? "settore scelto dall'AI: " + s.settore + " (" + exit.name() + ")"
            : "settore tenuto con inerzia: " + s.settore,
        row);
  }

  /** The first capital or victory city of the chain nations the Axis takes > threshold. */
  @Nullable
  private static String emergenza(
      final ProData proData, final ProOddsCalculator calc, final JsonObject out) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Config cfg = Config.get();
    final Set<String> nations = new HashSet<>(cfg.nazioni());
    final Set<GamePlayer> axis = new LinkedHashSet<>();
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      if (player.isAtWar(p)) {
        axis.add(p);
      }
    }
    for (final Territory t :
        data.getMap().getTerritories().stream()
            .sorted(Comparator.comparing(Territory::getName))
            .toList()) {
      if (t.isWater() || t.getOwner().isNull() || !nations.contains(t.getOwner().getName())) {
        continue;
      }
      final Optional<TerritoryAttachment> ta = TerritoryAttachment.get(t);
      if (!ta.map(TerritoryAttachment::isCapital).orElse(false)
          && ta.map(TerritoryAttachment::getVictoryCity).orElse(0) <= 0) {
        continue;
      }
      final double w =
          PonteConcentrato.contrattacco(proData, calc, t, List.of(), axis, new JsonObject())[0];
      if (w > cfg.sogliaEmergenza()) {
        out.addProperty("emergenza_vittoria_asse_pct", AlleatiR5.round1(w));
        return t.getName();
      }
    }
    return null;
  }

  // ============================================================================== combat hooks

  /** A landing in the sector this round (combat move, real board). */
  static void sbarco(final GameState data, final GamePlayer player, final String territorio) {
    try {
      final Stato s = stato(data, player);
      if (s.settore == null) {
        return;
      }
      s.sbarchi.add(new String[] {territorio, String.valueOf(data.getSequence().getRound())});
      salva(data, player, s);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, sbarco: " + e);
    }
  }

  /** The force reached the sector but nothing in it was landed (a real attempt that failed). */
  static void vuoto(final GameState data, final GamePlayer player, final JsonObject ctx) {
    try {
      final Stato s = stato(data, player);
      if (s.settore == null) {
        return;
      }
      s.vuoto = data.getSequence().getRound();
      salva(data, player, s);
      final JsonObject row = new JsonObject();
      row.addProperty("settore", s.settore == null ? "-" : s.settore);
      if (ctx.has("trasporti_in_portata")) {
        row.add("trasporti_in_portata", ctx.get("trasporti_in_portata"));
      }
      registra(
          data,
          player,
          "CATENA_VUOTO",
          "la forza arriva nel settore ma nessuno sbarco e' tenibile: tentativo fallito",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, tentativo: " + e);
    }
  }

  // ============================================================================== the shuttle

  /**
   * The non-combat move (real board, before the gathering of {@link SbarcoConcentrato}): the empty
   * transports load the troops at home or at a base and are returned (the gathering moves them
   * toward the sector); those that cannot load this turn go back toward the port with troops.
   */
  static List<Unit> spola(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Set<Unit> held) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final List<Unit> loadedNow = new ArrayList<>();
    try {
      final Config cfg = Config.get();
      final Predicate<Territory> free = SbarcoConcentrato.libera(player);
      // the empty transports that can still move
      final List<Unit> empty = new ArrayList<>();
      for (final Unit tr : ForzaSbarco.trasporti(data, player)) {
        if (!tr.isTransporting()
            && tr.getUnloaded().isEmpty()
            && tr.getMovementLeft().signum() > 0
            && !held.contains(tr)) {
          empty.add(tr);
        }
      }
      if (empty.isEmpty()) {
        return loadedNow;
      }
      // the ports: troops waiting on coastal friendly land with no enemy land next to it
      final Map<Territory, List<Unit>> waiting = porti(data, player, held);
      // the guard of capitals and factories
      guardia(proData, calc, waiting);
      final Map<Unit, Territory> where = posizioni(data, empty);
      int loadedUnits = 0;
      int returning = 0;
      final JsonArray moves = new JsonArray();
      final Set<Unit> used = new HashSet<>();
      // ports with most troops first
      final List<Territory> ports =
          waiting.entrySet().stream()
              .filter(e -> !e.getValue().isEmpty())
              .sorted(
                  Comparator.comparingInt(
                          (Map.Entry<Territory, List<Unit>> e) -> -e.getValue().size())
                      .thenComparing(e -> e.getKey().getName()))
              .map(Map.Entry::getKey)
              .toList();
      for (final Territory port : ports) {
        final List<Unit> troops = waiting.get(port);
        final List<Territory> zones =
            data.getMap().getNeighbors(port, Matches.territoryIsWater()).stream()
                .filter(free)
                .sorted(Comparator.comparing(Territory::getName))
                .toList();
        if (zones.isEmpty()) {
          continue;
        }
        // nearest empty transports that reach a zone of the port this turn
        final List<Unit> cands = new ArrayList<>();
        final Map<Unit, Route> routes = new HashMap<>();
        for (final Unit tr : empty) {
          if (used.contains(tr) || where.get(tr) == null) {
            continue;
          }
          Route best = null;
          for (final Territory z : zones) {
            final Optional<Route> r =
                SbarcoConcentrato.rottaVerso(data, player, where.get(tr), z, List.of(tr));
            if (r.isPresent() && r.get().getEnd().equals(z)) {
              if (best == null || r.get().numberOfSteps() < best.numberOfSteps()) {
                best = r.get();
              }
            }
          }
          if (best != null) {
            cands.add(tr);
            routes.put(tr, best);
          }
        }
        cands.sort(
            Comparator.comparingInt((Unit u) -> routes.get(u).numberOfSteps())
                .thenComparing(u -> u.getId().toString()));
        for (final Unit tr : cands) {
          if (troops.isEmpty()) {
            break;
          }
          final Route r = routes.get(tr);
          if (r.numberOfSteps() > 0
              && del.performMove(new MoveDescription(List.of(tr), r)).isPresent()) {
            continue;
          }
          used.add(tr);
          final Territory z = r.getEnd();
          int room = tr.getUnitAttachment().getTransportCapacity();
          final List<Unit> on = new ArrayList<>();
          for (final Unit u : new ArrayList<>(troops)) {
            final int c = u.getUnitAttachment().getTransportCost();
            if (c > room) {
              continue;
            }
            if (del.performMove(new MoveDescription(List.of(u), new Route(port, z), Map.of(u, tr)))
                .isEmpty()) {
              room -= c;
              on.add(u);
              troops.remove(u);
            }
          }
          held.add(tr);
          if (!on.isEmpty()) {
            held.addAll(on);
            loadedNow.add(tr);
            loadedUnits += on.size();
            final JsonObject m = new JsonObject();
            m.addProperty("porto", port.getName());
            m.addProperty("zona", z.getName());
            m.addProperty("unita", on.size());
            moves.add(m);
          }
        }
      }
      // the others go back toward the port with most troops (or the nearest port)
      final Set<Territory> portZones = new LinkedHashSet<>();
      for (final Territory p : ports) {
        data.getMap().getNeighbors(p, Matches.territoryIsWater()).stream()
            .filter(free)
            .forEach(portZones::add);
      }
      if (portZones.isEmpty()) {
        for (final Territory b : basi(data, player)) {
          if (b.isOwnedBy(player) && ProMatches.territoryHasInfraFactoryAndIsLand().test(b)) {
            data.getMap().getNeighbors(b, Matches.territoryIsWater()).stream()
                .filter(free)
                .forEach(portZones::add);
          }
        }
      }
      for (final Unit tr : empty) {
        if (used.contains(tr) || where.get(tr) == null || portZones.contains(where.get(tr))) {
          continue;
        }
        Route best = null;
        for (final Territory z : portZones) {
          final Optional<Route> full =
              data.getMap().getRouteForUnits(where.get(tr), z, free, List.of(tr), player);
          if (full.isPresent()
              && full.get().numberOfSteps() <= cfg.raggioSpola()
              && (best == null || full.get().numberOfSteps() < best.numberOfSteps())) {
            best = full.get();
          }
        }
        if (best == null) {
          continue;
        }
        final Optional<Route> r =
            SbarcoConcentrato.rottaVerso(data, player, where.get(tr), best.getEnd(), List.of(tr));
        if (r.isPresent()
            && r.get().numberOfSteps() > 0
            && del.performMove(new MoveDescription(List.of(tr), r.get())).isEmpty()) {
          held.add(tr);
          returning++;
        }
      }
      final JsonObject row = new JsonObject();
      row.addProperty("trasporti_vuoti", empty.size());
      row.addProperty("trasporti_caricati", loadedNow.size());
      row.addProperty("unita_caricate", loadedUnits);
      row.addProperty("trasporti_in_ritorno", returning);
      int left = 0;
      for (final List<Unit> l : waiting.values()) {
        left += l.size();
      }
      row.addProperty("truppe_ancora_ai_porti", left);
      row.add("carichi", moves);
      row.addProperty("settore", Optional.ofNullable(stato(data, player).settore).orElse("-"));
      registra(
          data,
          player,
          "CATENA_SPOLA",
          "spola: i trasporti vuoti caricano in patria o alla base e partono verso il settore",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, spola: " + e);
    }
    return loadedNow;
  }

  /** Own loadable troops on coastal friendly land with no enemy land next to it. */
  private static Map<Territory, List<Unit>> porti(
      final GameState data, final GamePlayer player, final Set<Unit> held) {
    final Map<Territory, List<Unit>> out = new LinkedHashMap<>();
    for (final Territory t :
        data.getMap().getTerritories().stream()
            .filter(x -> !x.isWater())
            .sorted(Comparator.comparing(Territory::getName))
            .toList()) {
      if (t.getOwner().isNull()
          || !(t.isOwnedBy(player) || player.isAllied(t.getOwner()))
          || ProUtils.isNeutralLand(t)
          || data.getMap().getNeighbors(t, Matches.territoryIsWater()).isEmpty()
          || data.getMap().getNeighbors(t, Matches.territoryIsLand()).stream()
              .anyMatch(n -> SbarcoConcentrato.bersaglioValido(player, n))) {
        continue;
      }
      final List<Unit> troops =
          t
              .getMatches(
                  Matches.unitIsOwnedBy(player)
                      .and(Matches.unitIsLand())
                      .and(Matches.unitIsNotInfrastructure())
                      .and(Matches.unitIsAaForAnything().negate())
                      .and(u -> u.getUnitAttachment().getTransportCost() > 0)
                      .and(u -> u.getUnitAttachment().getAttack(player) > 0)
                      .and(u -> u.getMovementLeft().signum() > 0)
                      .and(u -> !held.contains(u)))
              .stream()
              .sorted(
                  Comparator.comparingInt((Unit u) -> -u.getUnitAttachment().getTransportCost())
                      .thenComparingInt(u -> -u.getUnitAttachment().getAttack(player))
                      .thenComparing(u -> u.getId().toString()))
              .toList();
      if (!troops.isEmpty()) {
        out.put(t, new ArrayList<>(troops));
      }
    }
    return out;
  }

  /**
   * The guard of capitals and factories (as ponte_concentrato): the troops leaving them are cut
   * until the enemy's best attack wins at most 100 - Hard's win threshold.
   */
  private static void guardia(
      final ProData proData,
      final ProOddsCalculator calc,
      final Map<Territory, List<Unit>> waiting) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Territory> guarded = new LinkedHashSet<>();
    for (final Territory t : waiting.keySet()) {
      if (TerritoryAttachment.get(t).map(TerritoryAttachment::isCapital).orElse(false)
          || ProMatches.territoryHasInfraFactoryAndIsLand().test(t)) {
        guarded.add(t);
      }
    }
    if (guarded.isEmpty()) {
      return;
    }
    final Set<GamePlayer> enemies = new LinkedHashSet<>();
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      if (player.isAtWar(p)) {
        enemies.add(p);
      }
    }
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(guarded, guarded);
    final double limit = 100 - proData.getWinPercentage();
    for (final Territory t : guarded) {
      final List<Unit> att = ForzaSbarco.minaccia(tm, t, enemies);
      if (att.isEmpty()) {
        continue;
      }
      final List<Unit> leaving = waiting.get(t);
      int tries = 0;
      while (!leaving.isEmpty() && tries++ < 6) {
        final List<Unit> def =
            new ArrayList<>(
                t.getMatches(
                    Matches.isUnitAllied(player)
                        .and(Matches.unitIsLand().or(Matches.unitIsAir()))
                        .and(Matches.unitIsNotInfrastructure())));
        def.removeAll(leaving);
        if (ForzaSbarco.vittoria(proData, calc, t, att, def) <= limit) {
          break;
        }
        // keep half of those leaving at home (the last of the list: the cheapest)
        final int keep = Math.max(1, leaving.size() / 2);
        for (int i = 0; i < keep && !leaving.isEmpty(); i++) {
          leaving.remove(leaving.size() - 1);
        }
      }
    }
  }

  private static Map<Unit, Territory> posizioni(final GameState data, final Collection<Unit> us) {
    final Set<Unit> wanted = new HashSet<>(us);
    final Map<Unit, Territory> out = new HashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      for (final Unit u : t.getUnits()) {
        if (wanted.contains(u)) {
          out.put(u, t);
        }
      }
    }
    return out;
  }

  // ============================================================================== purchases

  private static final Map<String, String[]> IN_ATTESA = new ConcurrentHashMap<>();

  /**
   * The purchase orders sized on the transports, added to {@code base}: transports if the troops at
   * home exceed the room, troops if the transports have room (2 turns of shuttle), at most {@code
   * quota_pu_max}% of the PUs. At war only, with a sector.
   */
  public static Optional<ProPurchaseOrders> ordini(
      final ProData proData, final Optional<ProPurchaseOrders> base) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!attiva(data, player)) {
      return base;
    }
    try {
      final Config cfg = Config.get();
      final Stato s = stato(data, player);
      if (s.settore == null || !inGuerra(data, player)) {
        return base;
      }
      final Territory anchor = data.getMap().getTerritoryOrNull(s.settore);
      final Optional<ProPurchaseOption> trOpt = ForzaSbarco.opzioneTrasporto(proData);
      final List<ForzaSbarco.Opzione> land = ForzaSbarco.opzioniTruppe(proData);
      final Territory factory = fabbrica(data, player, anchor);
      if (anchor == null || trOpt.isEmpty() || land.isEmpty() || factory == null) {
        return base;
      }
      final int cap = trOpt.get().getUnitType().getUnitAttachment().getTransportCapacity();
      final List<Unit> transports = ForzaSbarco.trasporti(data, player);
      int room = 0;
      for (final Unit tr : transports) {
        room += tr.getUnitAttachment().getTransportCapacity();
      }
      int wait = 0;
      for (final List<Unit> l : porti(data, player, Set.of()).values()) {
        for (final Unit u : l) {
          wait += u.getUnitAttachment().getTransportCost();
        }
      }
      // the cycle: home -> sector -> home, 2 sea zones per turn
      int dist = 99;
      final Map<Territory, Integer> d =
          ForzaSbarco.distanze(
              data, data.getMap().getNeighbors(factory, Matches.territoryIsWater()), 14);
      for (final Territory z : zoneSettore(data, anchor)) {
        dist = Math.min(dist, d.getOrDefault(z, 99));
      }
      final int move = Math.max(1, trOpt.get().getMovement());
      final int cycle = Math.max(2, 2 * (int) Math.ceil(Math.max(1, dist) / (double) move));
      final double perTurn = room / (double) cycle;
      final double wanted = Math.max(cap, perTurn * cfg.turniScortaPatria());
      final int pus = player.getResources().getQuantity(Constants.PUS);
      int budget = (int) Math.floor(pus * cfg.quotaPuMax() / 100.0);
      final List<ProPurchaseOrders.Mandatory> add = new ArrayList<>();
      final JsonObject p = new JsonObject();
      int nTransports = 0;
      final Map<String, Integer> troops = new LinkedHashMap<>();
      if (wait > room) {
        nTransports =
            Math.min(
                cfg.trasportiMaxTurno(),
                Math.min(
                    (int) Math.ceil((wait - room) / (double) cap),
                    budget / Math.max(1, trOpt.get().getCost())));
        if (nTransports > 0) {
          add.add(
              new ProPurchaseOrders.Mandatory(
                  "trasporti_catena",
                  List.of(trOpt.get().getUnitType().getName()),
                  nTransports,
                  factory.getName()));
          budget -= nTransports * trOpt.get().getCost();
        }
      } else if (wait < wanted) {
        int missing = (int) Math.ceil(wanted - wait);
        final Map<String, Integer> cost = new HashMap<>();
        land.forEach(o -> cost.put(o.tipo(), o.costo()));
        int n = 0;
        outer:
        while (missing > 0 && n < cfg.truppeMaxTurno()) {
          final List<String> fill = ForzaSbarco.riempi(cap, land);
          if (fill.isEmpty()) {
            break;
          }
          for (final String t : fill) {
            final int c = cost.getOrDefault(t, 99);
            if (c > budget || n >= cfg.truppeMaxTurno() || missing <= 0) {
              break outer;
            }
            troops.merge(t, 1, Integer::sum);
            budget -= c;
            n++;
            missing -= land.stream().filter(o -> o.tipo().equals(t)).findFirst().get().posto();
          }
        }
        troops.forEach(
            (t, k) ->
                add.add(
                    new ProPurchaseOrders.Mandatory(
                        "truppe_catena", List.of(t), k, factory.getName())));
      }
      p.addProperty("settore", s.settore);
      p.addProperty("fabbrica", factory.getName());
      p.addProperty("trasporti", transports.size());
      p.addProperty("posto_trasporti", room);
      p.addProperty("truppe_ai_porti_posto", wait);
      p.addProperty("distanza_settore", dist);
      p.addProperty("ciclo_turni", cycle);
      p.addProperty("voluto_in_patria", AlleatiR5.round1(wanted));
      p.addProperty("ordine_trasporti", nTransports);
      final JsonObject tj = new JsonObject();
      troops.forEach(tj::addProperty);
      p.add("ordine_truppe", tj);
      p.addProperty("pu", pus);
      IN_ATTESA.put(
          player.getName(),
          new String[] {
            p.toString(),
            add.isEmpty()
                ? "trasporti e truppe in equilibrio: nessun ordine"
                : "ordini dimensionati sui trasporti ("
                    + nTransports
                    + " trasporti, "
                    + troops
                    + ")"
          });
      if (add.isEmpty()) {
        return base;
      }
      if (base.isEmpty()) {
        return Optional.of(
            new ProPurchaseOrders(
                "catena_sbarchi", List.of(), List.copyOf(add), List.of(), List.of(), 0));
      }
      final ProPurchaseOrders o = base.get();
      final List<ProPurchaseOrders.Mandatory> all = new ArrayList<>(o.mandatory());
      all.addAll(add);
      return Optional.of(
          new ProPurchaseOrders(
              o.label() + " + catena_sbarchi",
              o.mix(),
              List.copyOf(all),
              o.preferredPlacement(),
              o.stagingTerritories(),
              o.minimumShare()));
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, acquisti: " + e);
      return base;
    }
  }

  /** After the real purchase: the row of the orders (real game). Never throws. */
  public static void registraAcquisto(final GameState data, final GamePlayer player) {
    final String[] row = IN_ATTESA.remove(player.getName());
    if (row == null) {
      return;
    }
    try {
      registra(
          data,
          player,
          "CATENA_ACQUISTO",
          row[1],
          JsonParser.parseString(row[0]).getAsJsonObject());
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, registro acquisto: " + e);
    }
  }

  private static boolean inGuerra(final GameState data, final GamePlayer player) {
    final Optional<String> own = ProPlusSettings.allianceOf(data, player);
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      final Optional<String> theirs = ProPlusSettings.allianceOf(data, p);
      if (player.isAtWar(p) && theirs.isPresent() && !theirs.equals(own)) {
        return true;
      }
    }
    return false;
  }

  /** The own coastal factory nearest (by sea) to the sector. */
  @Nullable
  private static Territory fabbrica(
      final GameState data, final GamePlayer player, @Nullable final Territory anchor) {
    if (anchor == null) {
      return null;
    }
    final Set<Territory> zones = zoneSettore(data, anchor);
    Territory best = null;
    int bestD = Integer.MAX_VALUE;
    for (final Territory t :
        data.getMap().getTerritories().stream()
            .sorted(Comparator.comparing(Territory::getName))
            .toList()) {
      if (t.isWater()
          || !t.isOwnedBy(player)
          || !ProMatches.territoryHasInfraFactoryAndIsLand().test(t)
          || data.getMap().getNeighbors(t, Matches.territoryIsWater()).isEmpty()) {
        continue;
      }
      final Map<Territory, Integer> d =
          ForzaSbarco.distanze(data, data.getMap().getNeighbors(t, Matches.territoryIsWater()), 14);
      int m = 999;
      for (final Territory z : zones) {
        m = Math.min(m, d.getOrDefault(z, 999));
      }
      if (m < bestD) {
        bestD = m;
        best = t;
      }
    }
    return best;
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
