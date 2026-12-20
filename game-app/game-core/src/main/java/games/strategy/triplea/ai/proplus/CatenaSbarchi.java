package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.GameStep;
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
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * Step CATENA DI SBARCHI (17/12, rifatto il 18/12 come "catena 2"), switches {@link
 * StrategaInterruttori#CATENA_SBARCHI} and {@link StrategaInterruttori#CATENA_NODI_33} (nodes held
 * at 33% instead of 50%), data {@value #RESOURCE}, default off, on top of {@link ReteSbarchi} for
 * the nations of the data:
 *
 * <ol>
 *   <li>A sector (an important enemy target reachable by sea + the land within {@code
 *       distanza_settore}) chosen by the AI with a score (value x the Axis' weakness x closeness to
 *       a base); left only for a forced exit: base lost (owner at war), target taken, or {@code
 *       round_senza_progresso} rounds without progress (held nodes or allied force in the sector
 *       growing), counted from {@code round_inizio_conteggio}. Saved in the game ({@value #KEY} +
 *       alliance).
 *   <li>Landings, waits and gathering of {@link SbarcoConcentrato} only in the sector; the
 *       network's refusal is massing, not a failure.
 *   <li>The hold of a node and of an important target is estimated at the Axis counterattack,
 *       counting the allied reinforcements that move before it (booked: their nations move them
 *       there first, {@link #eseguiPrenotazioni}).
 *   <li>Node reinforcement: the loaded transports unload on held nodes of the sector that do not
 *       hold yet ({@link #rinforzaNodi}).
 *   <li>Shuttle home/bases -> sector; transports ordered when troops pile up at the ports.
 * </ol>
 *
 * Every decision goes to the register (type {@value #TIPO}).
 */
public final class CatenaSbarchi {
  private CatenaSbarchi() {}

  public static final String RESOURCE = "proplus/strategia/catena-sbarchi.json";
  public static final String KEY = "Pro+ catena sbarchi: ";
  static final String TIPO = "catena_sbarchi";

  record Config(
      boolean diDefault,
      List<String> nazioni,
      double sogliaNodi,
      double sogliaNodiVariante,
      int roundSenzaProgresso,
      int roundInizioConteggio,
      double crescitaMinimaForza,
      int distanzaSettore,
      double forzaMinima,
      int trasportiMaxTurno,
      int truppeMaxTurno,
      double quotaPuMax,
      int turniScortaPatria,
      int raggioSpola,
      int maxNodiRinforzati,
      int maxTrasportiPerNodo,
      double riduzioneMinimaRinforzo,
      int roundMaxAttesaAvvio,
      Map<String, Integer> dalRound) {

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
          v(p, "soglia_nodi").getAsDouble(),
          v(p, "soglia_nodi_variante").getAsDouble(),
          v(p, "round_senza_progresso").getAsInt(),
          v(p, "round_inizio_conteggio").getAsInt(),
          v(p, "crescita_minima_forza").getAsDouble(),
          v(p, "distanza_settore").getAsInt(),
          v(p, "forza_minima").getAsDouble(),
          v(p, "trasporti_max_turno").getAsInt(),
          v(p, "truppe_max_turno").getAsInt(),
          v(p, "quota_pu_max").getAsDouble(),
          v(p, "turni_scorta_patria").getAsInt(),
          v(p, "raggio_spola").getAsInt(),
          v(p, "max_nodi_rinforzati").getAsInt(),
          v(p, "max_trasporti_per_nodo").getAsInt(),
          v(p, "riduzione_minima_rinforzo").getAsDouble(),
          v(p, "round_max_attesa_avvio").getAsInt(),
          dalRound(v(p, "dal_round_per_nazione").getAsJsonObject()));
    }

    private static Map<String, Integer> dalRound(final JsonObject o) {
      final Map<String, Integer> out = new LinkedHashMap<>();
      o.entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsInt()));
      return Map.copyOf(out);
    }

    /** The first round in which {@code nation} shuttles and buys transports for the chain. */
    int primoRound(final String nation) {
      return dalRound.getOrDefault(nation, 1);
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
    return ReteSbarchi.attiva(data, player) && accesa(data, player);
  }

  /** The switch on for {@code player}'s alliance (any nation: also the reinforcing ones). */
  static boolean accesa(final GameState data, @Nullable final GamePlayer player) {
    if (player == null || data == null) {
      return false;
    }
    return ProPlusSettings.allianceOf(data, player)
        .map(a -> StrategaInterruttori.CATENA_SBARCHI.acceso(data.getProperties(), a))
        .orElse(false);
  }

  /**
   * The bookings work: the chain on, or (step PRESIDIO ALLEATO) the garrison lever on (it books the
   * allied reinforcements of its bases). Both off: nothing, as before.
   */
  static boolean prenotazioniAttive(final GameState data, @Nullable final GamePlayer player) {
    return accesa(data, player) || PresidioAlleato.acceso(data, player);
  }

  /** The hold threshold of the nodes: 50% (data), 33% with {@code catena_nodi33}. */
  static double sogliaNodi(final GameState data, final GamePlayer player) {
    final boolean low =
        ProPlusSettings.allianceOf(data, player)
            .map(a -> StrategaInterruttori.CATENA_NODI_33.acceso(data.getProperties(), a))
            .orElse(false);
    return low ? Config.get().sogliaNodiVariante() : Config.get().sogliaNodi();
  }

  // ============================================================================== the state

  /** A booking: allied units that go to a node in their own turn before the counterattack. */
  record Prenotazione(
      String territorio, String nazione, List<String> unita, int round, String da) {}

  /** The alliance's chain, saved in the game as JSON (strings only). */
  static final class Stato {
    int round = -1;
    @Nullable String settore;
    @Nullable String base;
    int dalRound = -1;
    int falliti;
    int cambi;
    int senzaProgresso;
    int ultimiNodi;
    double ultimaForza;
    int prenotate;
    int arrivate;
    int avviatoDal = -1;
    final List<String[]> sbarchi = new ArrayList<>();
    final List<Prenotazione> prenotazioni = new ArrayList<>();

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
        s.senzaProgresso = o.get("senza_progresso").getAsInt();
        s.ultimiNodi = o.get("ultimi_nodi").getAsInt();
        s.ultimaForza = o.get("ultima_forza").getAsDouble();
        s.prenotate = o.get("prenotate").getAsInt();
        s.arrivate = o.get("arrivate").getAsInt();
        s.avviatoDal = o.has("avviato_dal") ? o.get("avviato_dal").getAsInt() : -1;
        for (final JsonElement e : o.getAsJsonArray("sbarchi")) {
          final JsonObject x = e.getAsJsonObject();
          s.sbarchi.add(
              new String[] {x.get("territorio").getAsString(), x.get("round").getAsString()});
        }
        for (final JsonElement e : o.getAsJsonArray("prenotazioni")) {
          final JsonObject x = e.getAsJsonObject();
          final List<String> ids = new ArrayList<>();
          x.getAsJsonArray("unita").forEach(i -> ids.add(i.getAsString()));
          s.prenotazioni.add(
              new Prenotazione(
                  x.get("territorio").getAsString(),
                  x.get("nazione").getAsString(),
                  List.copyOf(ids),
                  x.get("round").getAsInt(),
                  x.get("da").getAsString()));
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
      o.addProperty("senza_progresso", senzaProgresso);
      o.addProperty("ultimi_nodi", ultimiNodi);
      o.addProperty("ultima_forza", ultimaForza);
      o.addProperty("prenotate", prenotate);
      o.addProperty("arrivate", arrivate);
      o.addProperty("avviato_dal", avviatoDal);
      final JsonArray a = new JsonArray();
      for (final String[] x : sbarchi) {
        final JsonObject j = new JsonObject();
        j.addProperty("territorio", x[0]);
        j.addProperty("round", Integer.parseInt(x[1]));
        a.add(j);
      }
      o.add("sbarchi", a);
      final JsonArray b = new JsonArray();
      for (final Prenotazione x : prenotazioni) {
        final JsonObject j = new JsonObject();
        j.addProperty("territorio", x.territorio());
        j.addProperty("nazione", x.nazione());
        final JsonArray ids = new JsonArray();
        x.unita().forEach(ids::add);
        j.add("unita", ids);
        j.addProperty("round", x.round());
        j.addProperty("da", x.da());
        b.add(j);
      }
      o.add("prenotazioni", b);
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
    BERSAGLIO_PRESO
  }

  /**
   * Progress (pure): more held nodes, or the allied force in the sector grown by more than {@code
   * crescitaMinima}.
   */
  static boolean progresso(
      final int nodi,
      final int nodiPrima,
      final double forza,
      final double forzaPrima,
      final double crescitaMinima) {
    return nodi > nodiPrima || forza > forzaPrima + crescitaMinima;
  }

  /**
   * The rounds without progress (pure): counted only from {@code inizio} (before it the UK alone
   * does not burn the sector), back to 0 with progress.
   */
  static int senzaProgresso(
      final int prima, final boolean progresso, final int round, final int inizio) {
    if (progresso) {
      return 0;
    }
    return round < inizio ? prima : prima + 1;
  }

  /**
   * The first round that counts for the progress (pure, catena 3): not before {@code base}, and
   * only once the chain has started in the sector (first landing or held node, {@code avviato}), at
   * the latest {@code maxWait} rounds after the sector was chosen ({@code dal}).
   */
  static int inizioConteggio(final int base, final int avviato, final int dal, final int maxWait) {
    if (avviato >= 0) {
      return Math.max(base, avviato + 1);
    }
    return dal < 0 ? Integer.MAX_VALUE : Math.max(base, dal) + maxWait;
  }

  /** The choice (pure): with a forced exit the best (the closed sector excluded by the caller). */
  @Nullable
  static String scegli(
      @Nullable final String attuale, final Map<String, Double> punteggi, final Uscita uscita) {
    final Optional<String> best =
        punteggi.entrySet().stream()
            .max(
                Map.Entry.<String, Double>comparingByValue()
                    .thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
            .map(Map.Entry::getKey);
    if (best.isEmpty()) {
      return uscita == Uscita.NESSUNA ? attuale : null;
    }
    if (attuale == null || uscita != Uscita.NESSUNA) {
      return best.get();
    }
    return attuale;
  }

  /**
   * The allied nations that move after {@code mover} and before {@code attacker} (pure, cyclic turn
   * order): they can reinforce a node before the counterattack.
   */
  static List<String> primaDelContrattacco(
      final List<String> ordine,
      final String mover,
      final String attacker,
      final Predicate<String> alleata) {
    final int i = ordine.indexOf(mover);
    final List<String> out = new ArrayList<>();
    if (i < 0) {
      return out;
    }
    for (int k = 1; k < ordine.size(); k++) {
      final String n = ordine.get((i + k) % ordine.size());
      if (n.equals(attacker)) {
        break;
      }
      if (alleata.test(n)) {
        out.add(n);
      }
    }
    return out;
  }

  // ============================================================================== the map

  /** The sector's land: the anchor and the land within distanza_settore. */
  static Map<Territory, Integer> area(final GameState data, final Territory anchor) {
    return ReteSbarchi.distanzeTerra(data, anchor, Config.get().distanzaSettore());
  }

  /** The sector's unload zones: sea zones next to its land. */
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

  /**
   * The stall of the network with the chain: a round without progress unlocks the strike on the
   * important target (the sector changes after round_senza_progresso).
   */
  static boolean stallo(final GameState data, final GamePlayer player) {
    return stato(data, player).senzaProgresso >= 1;
  }

  /**
   * Bases: coastal land of a chain nation, its own from the start, not at war with {@code player}
   * (before the war the USA are not allied to the UK: London is still a base), not next to an
   * enemy.
   */
  private static List<Territory> basi(final GameState data, final GamePlayer player) {
    final Set<String> nations = new HashSet<>(Config.get().nazioni());
    final List<Territory> out = new ArrayList<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.isWater()
          || t.getOwner().isNull()
          || !nations.contains(t.getOwner().getName())
          || player.isAtWar(t.getOwner())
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

  /** The land TUV of {@code who} in the given land, weighted by the distance from the anchor. */
  private static double forza(
      final ProData proData, final Map<Territory, Integer> area, final Predicate<Unit> who) {
    double out = 0;
    for (final var e : area.entrySet()) {
      final double w = e.getValue() <= 1 ? 1.0 : 0.5;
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

  /** The allied land force in the allied land of the sector. */
  private static double forzaAlleata(
      final ProData proData, final GamePlayer player, final Territory anchor) {
    final Map<Territory, Integer> friendly = new LinkedHashMap<>();
    area(proData.getData(), anchor)
        .forEach(
            (t, d) -> {
              if (!t.getOwner().isNull() && player.isAllied(t.getOwner())) {
                friendly.put(t, d);
              }
            });
    return forza(proData, friendly, u -> player.isAllied(u.getOwner()));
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
    return nodiTenuti(data, player, anchor).size();
  }

  private static List<Territory> nodiTenuti(
      final GameState data, final GamePlayer player, final Territory anchor) {
    final List<Territory> out = new ArrayList<>();
    for (final Territory t : area(data, anchor).keySet()) {
      if (t.isWater() || t.getOwner().isNull() || !player.isAllied(t.getOwner())) {
        continue;
      }
      if (TerritoryAttachment.get(t)
          .flatMap(TerritoryAttachment::getOriginalOwner)
          .map(player::isAtWar)
          .orElse(false)) {
        out.add(t);
      }
    }
    out.sort(Comparator.comparing(Territory::getName));
    return out;
  }

  // ============================================================================== the round

  /**
   * At the purchase of a chain nation (real board): the first one of the round measures the
   * progress and chooses the sector. Never throws.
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
      decidi(proData, s, round, s.round != round);
      salva(data, player, s);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, inizio del round: " + e);
    }
  }

  private static void decidi(
      final ProData proData, final Stato s, final int round, final boolean measure) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Config cfg = Config.get();
    final JsonObject row = new JsonObject();
    final Territory current =
        s.settore == null ? null : data.getMap().getTerritoryOrNull(s.settore);
    // 1. last round: landings pushed back (log) and the progress of the sector
    final List<String> landed = new ArrayList<>();
    for (final String[] x : s.sbarchi) {
      if (Integer.parseInt(x[1]) == round - 1) {
        landed.add(x[0]);
      }
    }
    final int nodes = current == null ? 0 : nodi(data, player, current);
    final double force = current == null ? 0 : forzaAlleata(proData, player, current);
    if (measure && current != null) {
      final long lost =
          landed.stream()
              .map(data.getMap()::getTerritoryOrNull)
              .filter(t -> t != null && (t.getOwner().isNull() || !player.isAllied(t.getOwner())))
              .count();
      if (lost > 0) {
        s.falliti++;
      }
      final boolean progress =
          progresso(nodes, s.ultimiNodi, force, s.ultimaForza, cfg.crescitaMinimaForza());
      s.senzaProgresso =
          senzaProgresso(
              s.senzaProgresso,
              progress,
              round,
              inizioConteggio(
                  cfg.roundInizioConteggio(), s.avviatoDal, s.dalRound, cfg.roundMaxAttesaAvvio()));
      row.addProperty("progresso", progress);
      row.addProperty("sbarchi_respinti", lost);
    }
    if (s.avviatoDal < 0 && current != null && (nodes > 0 || !landed.isEmpty())) {
      s.avviatoDal = round - 1;
    }
    s.sbarchi.removeIf(x -> Integer.parseInt(x[1]) < round - 1);
    final JsonArray lj = new JsonArray();
    landed.forEach(lj::add);
    row.add("sbarchi_round_prima", lj);
    row.addProperty("nodi_prima", s.ultimiNodi);
    row.addProperty("forza_prima", AlleatiR5.round1(s.ultimaForza));
    // 2. forced exits
    Uscita exit = Uscita.NESSUNA;
    String closed = null;
    if (current == null) {
      exit = Uscita.PRIMA_SCELTA;
    } else if (!current.getOwner().isNull() && player.isAllied(current.getOwner())) {
      exit = Uscita.BERSAGLIO_PRESO;
    } else if (s.base != null
        && Optional.ofNullable(data.getMap().getTerritoryOrNull(s.base))
            .map(b -> b.getOwner().isNull() || player.isAtWar(b.getOwner()))
            .orElse(false)) {
      exit = Uscita.BASE_PERSA;
    } else if (s.senzaProgresso >= cfg.roundSenzaProgresso()) {
      exit = Uscita.SETTORE_CHIUSO;
      closed = current.getName();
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
      final double local = forzaAlleata(proData, player, a);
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
      if (base == null || a.getName().equals(closed)) {
        continue;
      }
      final double sc = punteggio(value, ours + local, axis, dist, cfg.forzaMinima());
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
    final String chosen = scegli(s.settore, scores, exit);
    final boolean changed = chosen != null && !chosen.equals(s.settore);
    final String before = s.settore;
    if (changed) {
      if (before != null) {
        s.cambi++;
      }
      s.settore = chosen;
      s.dalRound = round;
      s.senzaProgresso = 0;
      s.avviatoDal = -1;
    }
    if (chosen != null) {
      s.base = baseOf.getOrDefault(chosen, s.base);
    }
    // the reference for next round's progress: the (new) sector now
    final Territory now = s.settore == null ? null : data.getMap().getTerritoryOrNull(s.settore);
    s.ultimiNodi = now == null ? 0 : nodi(data, player, now);
    s.ultimaForza = now == null ? 0 : forzaAlleata(proData, player, now);
    s.round = round;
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
    row.addProperty("nodi_tenuti", s.ultimiNodi);
    row.addProperty("forza_alleata", AlleatiR5.round1(s.ultimaForza));
    row.addProperty("round_senza_progresso", s.senzaProgresso);
    row.addProperty("avviato_dal", s.avviatoDal);
    row.addProperty("sbarchi_respinti_totali", s.falliti);
    row.addProperty("soglia_nodi", sogliaNodi(data, player));
    row.addProperty("cambi", s.cambi);
    row.addProperty("rinforzi_prenotati", s.prenotate);
    row.addProperty("rinforzi_arrivati", s.arrivate);
    registra(
        data,
        player,
        changed ? (before == null ? "CATENA_SCELTA" : "CATENA_CAMBIO") : "CATENA_STATO",
        changed
            ? "settore scelto dall'AI: " + s.settore + " (" + exit.name() + ")"
            : "settore tenuto: " + s.settore,
        row);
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

  /**
   * The force reaches the sector but the network lands nothing (no holdable landing): the chain is
   * massing, not a failure. Register only.
   */
  static void vuoto(final GameState data, final GamePlayer player, final JsonObject ctx) {
    try {
      final Stato s = stato(data, player);
      if (s.settore == null) {
        return;
      }
      final JsonObject row = new JsonObject();
      row.addProperty("settore", s.settore);
      if (ctx.has("trasporti_in_portata")) {
        row.add("trasporti_in_portata", ctx.get("trasporti_in_portata"));
      }
      registra(
          data,
          player,
          "CATENA_AMMASSO",
          "la forza arriva nel settore ma nessuno sbarco e' tenibile: si ammassa (non e' un"
              + " fallimento)",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, ammasso: " + e);
    }
  }

  // ============================================================================== the hold

  /** The hold of a node: the Axis' retake %, the reinforcements counted, the main attacker. */
  record Tenuta(double ripresa, List<Unit> rinforzi, String attaccante) {}

  /**
   * The hold of {@code t} at the moment of the Axis counterattack: the allied defenders there now,
   * {@code ours} (the units that will be there after this turn) and the reinforcements of the
   * allied nations that move after {@code player} and before the main attacker (land units next to
   * it, air units in range, the cargo of their loaded transports near it), not already booked.
   */
  static Tenuta tenuta(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Collection<Unit> ours,
      final Set<GamePlayer> axis,
      final JsonObject row) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(List.of(t), List.of(t));
    final var max = tm.getEnemyAttackOptions().getMax(t);
    final Set<Unit> att = new LinkedHashSet<>();
    final Set<Unit> bombard = new LinkedHashSet<>();
    if (max != null) {
      max.getMaxUnits().stream().filter(u -> axis.contains(u.getOwner())).forEach(att::add);
      max.getMaxAmphibUnits().stream().filter(u -> axis.contains(u.getOwner())).forEach(att::add);
      max.getMaxBombardUnits().stream()
          .filter(u -> axis.contains(u.getOwner()))
          .forEach(bombard::add);
    }
    final Map<GamePlayer, Double> tuv = new HashMap<>();
    for (final Unit u : att) {
      tuv.merge(u.getOwner(), (double) proData.getUnitValueMap().getInt(u.getType()), Double::sum);
    }
    final String attacker =
        tuv.entrySet().stream()
            .max(
                Map.Entry.<GamePlayer, Double>comparingByValue()
                    .thenComparing(e -> e.getKey().getName()))
            .map(e -> e.getKey().getName())
            .orElse("-");
    final Set<String> booked = prenotateOra(data, player);
    final Set<Unit> def = new LinkedHashSet<>();
    t.getMatches(
            Matches.isUnitAllied(player)
                .and(Matches.unitIsLand().or(Matches.unitIsAir()))
                .and(Matches.unitIsNotInfrastructure()))
        .forEach(def::add);
    // the units booked for this node by earlier nations are counted (they will be there)
    def.addAll(prenotatePer(data, player, t));
    def.addAll(ours);
    final List<Unit> rinf = new ArrayList<>();
    for (final String n :
        primaDelContrattacco(
            ordineTurni(data),
            player.getName(),
            attacker,
            x ->
                Optional.ofNullable(data.getPlayerList().getPlayerId(x))
                    .map(p -> !p.equals(player) && player.isAllied(p))
                    .orElse(false))) {
      final GamePlayer ally = data.getPlayerList().getPlayerId(n);
      for (final Unit u : rinforziDi(data, ally, t)) {
        if (!booked.contains(u.getId().toString()) && def.add(u)) {
          rinf.add(u);
        }
      }
    }
    final List<Unit> attL = new ArrayList<>(att);
    attL.sort(Comparator.comparing(u -> u.getId().toString()));
    final double pct =
        attL.isEmpty()
            ? 0
            : def.isEmpty()
                ? 100
                : calc.calculateBattleResults(
                        proData, t, attL, new ArrayList<>(def), new ArrayList<>(bombard))
                    .getWinPercentage();
    row.addProperty("contrattacco_nazione", attacker);
    row.addProperty("unita_asse_in_portata", att.size());
    row.addProperty("difensori_con_rinforzi", def.size());
    row.addProperty("rinforzi_alleati", rinf.size());
    row.addProperty("ripresa_asse_con_rinforzi", AlleatiR5.round1(pct));
    return new Tenuta(pct, rinf, attacker);
  }

  /** The turn order of the game's nations (the combat move steps). */
  static List<String> ordineTurni(final GameState data) {
    final List<String> out = new ArrayList<>();
    for (final GameStep step : data.getSequence()) {
      final GamePlayer p = step.getPlayerId();
      if (p != null
          && !p.isNull()
          && step.getName().endsWith("CombatMove")
          && !out.contains(p.getName())) {
        out.add(p.getName());
      }
    }
    return out;
  }

  /**
   * The units of {@code ally} that can reach {@code t} in its turn: land units next to it (not in a
   * capital), air units in range, the cargo of its loaded transports in reach of a zone next to it.
   */
  static List<Unit> rinforziDi(final GameState data, final GamePlayer ally, final Territory t) {
    final List<Unit> out = new ArrayList<>();
    for (final Territory x : data.getMap().getNeighbors(t, Matches.territoryIsLand())) {
      if (x.getOwner().isNull()
          || !ally.isAllied(x.getOwner())
          || TerritoryAttachment.get(x).map(TerritoryAttachment::isCapital).orElse(false)) {
        continue;
      }
      x.getUnits().stream()
          .filter(u -> u.isOwnedBy(ally) && combattente(u))
          .sorted(Comparator.comparing(u -> u.getId().toString()))
          .forEach(out::add);
    }
    final Predicate<Territory> air = ProMatches.territoryCanMoveAirUnits(data, ally, false);
    for (final Territory x :
        data.getMap().getTerritories().stream()
            .sorted(Comparator.comparing(Territory::getName))
            .toList()) {
      if (x.equals(t)) {
        continue;
      }
      for (final Unit u : x.getUnits()) {
        if (!u.isOwnedBy(ally)
            || !Matches.unitIsAir().test(u)
            || Matches.unitIsStrategicBomber().test(u)
            || u.getUnitAttachment().getDefense(ally) <= 0) {
          continue;
        }
        final int d = data.getMap().getDistance(x, t, air);
        if (d >= 0 && d <= u.getUnitAttachment().getMovement(ally)) {
          out.add(u);
        }
      }
    }
    final List<Territory> unload =
        data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream()
            .filter(SbarcoConcentrato.libera(ally))
            .toList();
    if (!unload.isEmpty()) {
      for (final Territory z :
          SbarcoConcentrato.distanze(data, unload, 2, SbarcoConcentrato.libera(ally)).keySet()) {
        for (final Unit tr : z.getUnits()) {
          if (tr.isOwnedBy(ally) && Matches.unitIsSeaTransport().test(tr)) {
            tr.getTransporting().stream()
                .filter(
                    u ->
                        Matches.unitIsLand().test(u)
                            && Matches.unitIsNotInfrastructure().test(u)
                            && u.getUnitAttachment().getDefense(u.getOwner()) > 0)
                .sorted(Comparator.comparing(u -> u.getId().toString()))
                .forEach(out::add);
          }
        }
      }
    }
    return out;
  }

  private static boolean combattente(final Unit u) {
    return Matches.unitIsLand().test(u)
        && Matches.unitIsNotInfrastructure().test(u)
        && u.getMovementLeft().intValue() >= 1
        && Matches.unitIsBeingTransported().negate().test(u)
        && (u.getUnitAttachment().getAttack(u.getOwner()) > 0
            || u.getUnitAttachment().getDefense(u.getOwner()) > 0);
  }

  // ============================================================================== bookings

  /** The ids of the units booked this round (any node). */
  static Set<String> prenotateOra(final GameState data, final GamePlayer player) {
    final int round = data.getSequence().getRound();
    final Set<String> out = new HashSet<>();
    for (final Prenotazione p : stato(data, player).prenotazioni) {
      if (p.round() == round) {
        out.addAll(p.unita());
      }
    }
    return out;
  }

  /** The units booked this round for {@code t} (still alive). */
  static List<Unit> prenotatePer(final GameState data, final GamePlayer player, final Territory t) {
    final int round = data.getSequence().getRound();
    final Set<String> ids = new HashSet<>();
    for (final Prenotazione p : stato(data, player).prenotazioni) {
      if (p.round() == round && p.territorio().equals(t.getName())) {
        ids.addAll(p.unita());
      }
    }
    if (ids.isEmpty()) {
      return List.of();
    }
    final List<Unit> out = new ArrayList<>();
    for (final Territory x : data.getMap().getTerritories()) {
      for (final Unit u : x.getUnits()) {
        if (ids.contains(u.getId().toString())) {
          out.add(u);
        }
      }
    }
    return out;
  }

  /**
   * Books {@code rinforzi} for {@code t} (their nations move them there first in their turn). Never
   * throws.
   */
  static void prenota(
      final GameState data,
      final GamePlayer player,
      final Territory t,
      final Collection<Unit> rinforzi) {
    if (rinforzi.isEmpty()) {
      return;
    }
    try {
      final int round = data.getSequence().getRound();
      final Stato s = stato(data, player);
      s.prenotazioni.removeIf(p -> p.round() < round);
      final Map<String, List<String>> byNation = new TreeMap<>();
      for (final Unit u : rinforzi) {
        byNation
            .computeIfAbsent(u.getOwner().getName(), k -> new ArrayList<>())
            .add(u.getId().toString());
      }
      final JsonArray j = new JsonArray();
      for (final var e : byNation.entrySet()) {
        s.prenotazioni.add(
            new Prenotazione(
                t.getName(), e.getKey(), List.copyOf(e.getValue()), round, player.getName()));
        s.prenotate += e.getValue().size();
        final JsonObject o = new JsonObject();
        o.addProperty("nazione", e.getKey());
        o.addProperty("unita", e.getValue().size());
        j.add(o);
      }
      salva(data, player, s);
      final JsonObject row = new JsonObject();
      row.addProperty("territorio", t.getName());
      row.add("rinforzi", j);
      registra(
          data,
          player,
          "CATENA_PRENOTAZIONE",
          "rinforzi alleati prenotati per il nodo: arrivano prima del contrattacco dell'Asse",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, prenotazione: " + e);
    }
  }

  /** The units of {@code player} booked this round (kept out of Hard's attacks). */
  public static Set<Unit> unitaPrenotate(final GameState data, final GamePlayer player) {
    if (!prenotazioniAttive(data, player)) {
      return Set.of();
    }
    try {
      final int round = data.getSequence().getRound();
      final Set<String> ids = new HashSet<>();
      for (final Prenotazione p : stato(data, player).prenotazioni) {
        if (p.round() == round && p.nazione().equals(player.getName())) {
          ids.addAll(p.unita());
        }
      }
      if (ids.isEmpty()) {
        return Set.of();
      }
      final Set<Unit> out = new LinkedHashSet<>();
      for (final Territory x : data.getMap().getTerritories()) {
        for (final Unit u : x.getUnits()) {
          if (u.isOwnedBy(player) && ids.contains(u.getId().toString())) {
            out.add(u);
          }
        }
      }
      return out;
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, unita' prenotate: " + e);
      return Set.of();
    }
  }

  /**
   * The non-combat move of a booked nation (real board, before Hard): the booked units go to their
   * node first (land units next to it, air units, the cargo of loaded transports). Returns the
   * units moved (kept by Hard). Never throws.
   */
  public static Set<Unit> eseguiPrenotazioni(final ProData proData, final IMoveDelegate del) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Unit> moved = new LinkedHashSet<>();
    if (!prenotazioniAttive(data, player)) {
      return moved;
    }
    try {
      final int round = data.getSequence().getRound();
      final Stato s = stato(data, player);
      final List<Prenotazione> mine =
          s.prenotazioni.stream()
              .filter(p -> p.round() == round && p.nazione().equals(player.getName()))
              .toList();
      if (mine.isEmpty()) {
        return moved;
      }
      final Map<String, Unit> byId = new HashMap<>();
      final Map<Unit, Territory> at = new HashMap<>();
      for (final Territory x : data.getMap().getTerritories()) {
        for (final Unit u : x.getUnits()) {
          if (u.isOwnedBy(player)) {
            byId.put(u.getId().toString(), u);
            at.put(u, x);
          }
        }
      }
      final Predicate<Territory> air = ProMatches.territoryCanMoveAirUnits(data, player, false);
      int arrivedAll = 0;
      for (final Prenotazione p : mine) {
        final Territory t = data.getMap().getTerritoryOrNull(p.territorio());
        int arrived = 0;
        String why = "";
        if (t == null || t.getOwner().isNull() || !player.isAllied(t.getOwner())) {
          why = "nodo perso prima del turno";
        } else {
          final Map<Unit, List<Unit>> byTransport = new LinkedHashMap<>();
          for (final String id : p.unita()) {
            final Unit u = byId.get(id);
            if (u == null || moved.contains(u)) {
              continue;
            }
            if (Matches.unitIsBeingTransported().test(u) && u.getTransportedBy() != null) {
              byTransport.computeIfAbsent(u.getTransportedBy(), k -> new ArrayList<>()).add(u);
              continue;
            }
            final Territory from = at.get(u);
            if (from == null || from.equals(t)) {
              if (t.equals(from)) {
                arrived++;
                moved.add(u);
              }
              continue;
            }
            final Optional<Route> r =
                Matches.unitIsAir().test(u)
                    ? data.getMap().getRouteForUnit(from, t, air, u, player)
                    : data.getMap().getNeighbors(t).contains(from)
                        ? Optional.of(new Route(from, t))
                        : Optional.empty();
            if (r.isEmpty() || r.get().numberOfSteps() > u.getMovementLeft().intValue()) {
              continue;
            }
            if (del.performMove(new MoveDescription(List.of(u), r.get())).isEmpty()) {
              arrived++;
              moved.add(u);
            }
          }
          for (final var e : byTransport.entrySet()) {
            final Unit tr = e.getKey();
            final Territory from = at.get(tr);
            if (from == null) {
              continue;
            }
            final List<Unit> cargo = new ArrayList<>(tr.getTransporting());
            final Optional<Territory> zone = zonaVerso(data, player, from, t, tr, cargo);
            if (zone.isEmpty()) {
              continue;
            }
            if (!zone.get().equals(from)) {
              final List<Unit> all = new ArrayList<>(List.of(tr));
              all.addAll(cargo);
              final Optional<Route> r =
                  SbarcoConcentrato.rottaVerso(data, player, from, zone.get(), all);
              if (r.isEmpty()
                  || !r.get().getEnd().equals(zone.get())
                  || del.performMove(new MoveDescription(all, r.get())).isPresent()) {
                continue;
              }
            }
            if (del.performMove(new MoveDescription(cargo, new Route(zone.get(), t))).isEmpty()) {
              arrived += (int) cargo.stream().filter(u -> e.getValue().contains(u)).count();
              moved.add(tr);
              moved.addAll(cargo);
            }
          }
        }
        arrivedAll += arrived;
        final JsonObject row = new JsonObject();
        row.addProperty("territorio", p.territorio());
        row.addProperty("prenotata_da", p.da());
        row.addProperty("unita_prenotate", p.unita().size());
        row.addProperty("unita_arrivate", arrived);
        if (!why.isEmpty()) {
          row.addProperty("motivo", why);
        }
        registra(
            data,
            player,
            "CATENA_PRENOTAZIONE_ESITO",
            "rinforzi prenotati: arrivati " + arrived + " su " + p.unita().size(),
            row);
      }
      s.arrivate += arrivedAll;
      salva(data, player, s);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, esecuzione prenotazioni: " + e);
    }
    return moved;
  }

  /** A free zone next to {@code t} the transport reaches this turn (its own zone first). */
  private static Optional<Territory> zonaVerso(
      final GameData data,
      final GamePlayer player,
      final Territory from,
      final Territory t,
      final Unit tr,
      final List<Unit> cargo) {
    final List<Territory> zones =
        data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream()
            .filter(SbarcoConcentrato.libera(player))
            .sorted(Comparator.comparing(Territory::getName))
            .toList();
    if (zones.contains(from)) {
      return Optional.of(from);
    }
    final List<Unit> all = new ArrayList<>(List.of(tr));
    all.addAll(cargo);
    Territory best = null;
    int steps = Integer.MAX_VALUE;
    for (final Territory z : zones) {
      final Optional<Route> r = SbarcoConcentrato.rottaVerso(data, player, from, z, all);
      if (r.isPresent() && r.get().getEnd().equals(z) && r.get().numberOfSteps() < steps) {
        steps = r.get().numberOfSteps();
        best = z;
      }
    }
    return Optional.ofNullable(best);
  }

  // ============================================================================== node
  // reinforcement

  /**
   * The non-combat move of a chain nation (real board, after the shuttle): the loaded transports
   * that reach a held node of the sector whose hold (with the booked and the expected allied
   * reinforcements) is not enough unload there, one transport at a time until the node holds (not
   * if it does not hold even with all of them). Returns the transports used (with their cargo now
   * ashore). Never throws.
   */
  static List<Unit> rinforzaNodi(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final List<Unit> onBoard,
      final Set<Unit> held) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final List<Unit> used = new ArrayList<>();
    try {
      final Config cfg = Config.get();
      final Stato s = stato(data, player);
      final Territory anchor =
          s.settore == null ? null : data.getMap().getTerritoryOrNull(s.settore);
      if (anchor == null) {
        return used;
      }
      final double limit = sogliaNodi(data, player);
      final Set<GamePlayer> axis = new LinkedHashSet<>();
      for (final GamePlayer p : data.getPlayerList().getPlayers()) {
        if (player.isAtWar(p)) {
          axis.add(p);
        }
      }
      final List<Territory> nodes = nodiDaRinforzare(data, player);
      final Map<Unit, Territory> where = posizioni(data, onBoard);
      int done = 0;
      int holding = 0;
      int noReach = 0;
      int useless = 0;
      int examined = 0;
      for (final Territory t : nodes) {
        if (done >= cfg.maxNodiRinforzati()) {
          break;
        }
        examined++;
        final JsonObject row = new JsonObject();
        row.addProperty("territorio", t.getName());
        Tenuta h = tenuta(proData, calc, t, List.of(), axis, row);
        final double before = h.ripresa();
        if (before <= limit) {
          holding++;
          continue;
        }
        // the transports that reach a zone next to the node this turn
        final Map<Unit, Territory> reach = new LinkedHashMap<>();
        for (final Unit tr : onBoard) {
          if (used.contains(tr) || where.get(tr) == null || !tr.isTransporting()) {
            continue;
          }
          zonaVerso(data, player, where.get(tr), t, tr, new ArrayList<>(tr.getTransporting()))
              .ifPresent(z -> reach.put(tr, z));
        }
        if (reach.isEmpty()) {
          noReach++;
          continue;
        }
        final List<Unit> chosen = new ArrayList<>();
        final List<Unit> ours = new ArrayList<>();
        for (final Unit tr : reach.keySet()) {
          if (chosen.size() >= cfg.maxTrasportiPerNodo()) {
            break;
          }
          chosen.add(tr);
          ours.addAll(tr.getTransporting());
          h = tenuta(proData, calc, t, ours, axis, new JsonObject());
          if (h.ripresa() <= limit) {
            break;
          }
        }
        // catena 3: fed also below the threshold when the retake drops enough (it lasts longer and
        // costs the Axis more); not fed if even every transport in reach changes little
        final boolean partial =
            h.ripresa() > limit && before - h.ripresa() >= cfg.riduzioneMinimaRinforzo();
        if (h.ripresa() > limit && !partial) {
          useless++;
          row.addProperty("ripresa_asse_prima", AlleatiR5.round1(before));
          row.addProperty("ripresa_asse_con_tutti", AlleatiR5.round1(h.ripresa()));
          row.addProperty("trasporti_in_portata", reach.size());
          registra(
              data,
              player,
              "CATENA_RINFORZO_INUTILE",
              "il nodo non regge neanche con tutti i trasporti che arrivano: niente rinforzo",
              row);
          continue;
        }
        int landed = 0;
        for (final Unit tr : chosen) {
          final Territory from = where.get(tr);
          final Territory z = reach.get(tr);
          final List<Unit> cargo = new ArrayList<>(tr.getTransporting());
          if (!z.equals(from)) {
            final List<Unit> all = new ArrayList<>(List.of(tr));
            all.addAll(cargo);
            final Optional<Route> r = SbarcoConcentrato.rottaVerso(data, player, from, z, all);
            if (r.isEmpty()
                || !r.get().getEnd().equals(z)
                || del.performMove(new MoveDescription(all, r.get())).isPresent()) {
              continue;
            }
          }
          if (del.performMove(new MoveDescription(cargo, new Route(z, t))).isEmpty()) {
            landed += cargo.size();
            used.add(tr);
            held.add(tr);
            held.addAll(cargo);
          }
        }
        if (landed == 0) {
          continue;
        }
        done++;
        // the expected allied reinforcements are booked for the node
        final Tenuta after = tenuta(proData, calc, t, List.of(), axis, new JsonObject());
        prenota(data, player, t, after.rinforzi());
        row.addProperty("ripresa_asse_prima", AlleatiR5.round1(before));
        row.addProperty("ripresa_asse_dopo", AlleatiR5.round1(after.ripresa()));
        row.addProperty("soglia_nodi", limit);
        row.addProperty("trasporti", chosen.size());
        row.addProperty("unita_sbarcate", landed);
        row.addProperty("parziale", partial);
        row.addProperty("settore", s.settore);
        registra(
            data,
            player,
            "CATENA_RINFORZO",
            partial
                ? "rinforzo parziale di un nodo: non arriva alla soglia ma la ripresa dell'Asse"
                    + " scende di molto"
                : "rinforzo di un nodo del settore: sbarco su un territorio gia' alleato",
            row);
      }
      final JsonObject sum = new JsonObject();
      sum.addProperty("trasporti_carichi", onBoard.size());
      sum.addProperty("nodi_del_settore", nodes.size());
      sum.addProperty("nodi_esaminati", examined);
      sum.addProperty("nodi_che_reggono", holding);
      sum.addProperty("nodi_senza_trasporti_in_portata", noReach);
      sum.addProperty("nodi_inutili", useless);
      sum.addProperty("nodi_rinforzati", done);
      sum.addProperty("settore", s.settore);
      registra(
          data,
          player,
          "CATENA_RINFORZO_QUADRO",
          "quadro del rinforzo dei nodi in questo turno",
          sum);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] CATENA, rinforzo dei nodi: " + e);
    }
    return used;
  }

  /**
   * The nodes to feed (real board): the held nodes of the sector and the allied land of the sector
   * next to the enemy. Empty without a sector.
   */
  static List<Territory> nodiDaRinforzare(final GameState data, final GamePlayer player) {
    final Stato s = stato(data, player);
    final Territory anchor = s.settore == null ? null : data.getMap().getTerritoryOrNull(s.settore);
    if (anchor == null) {
      return List.of();
    }
    final List<Territory> nodes = new ArrayList<>(nodiTenuti(data, player, anchor));
    for (final Territory t : area(data, anchor).keySet()) {
      if (!t.isWater()
          && !t.getOwner().isNull()
          && player.isAllied(t.getOwner())
          && !nodes.contains(t)
          && data.getMap().getNeighbors(t, Matches.territoryIsLand()).stream()
              .anyMatch(n -> SbarcoConcentrato.bersaglioValido(player, n))) {
        nodes.add(t);
      }
    }
    return nodes;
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
      // step PRESSIONE A OVEST: minaccia_ovest has its own first round (checked by the caller)
      if (attiva(data, player)
          && data.getSequence().getRound() < cfg.primoRound(player.getName())) {
        return loadedNow;
      }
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
            if (c > room
                || !port.getUnits().contains(u)
                || Matches.unitIsBeingTransported().test(u)
                || !z.getUnits().contains(tr)) {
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
  static Map<Territory, List<Unit>> porti(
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
  static void guardia(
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
      if (s.settore == null
          || !inGuerra(data, player)
          || data.getSequence().getRound() < cfg.primoRound(player.getName())) {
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
