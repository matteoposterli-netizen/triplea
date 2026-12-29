package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.engine.data.properties.GameProperties;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import javax.annotation.Nullable;

/**
 * Step RETE DI SBARCHI (14/12, Matteo's "imprinting": network, succession, reinforcement), switch
 * {@link StrategaInterruttori#RETE_SBARCHI}, data {@value #RESOURCE}, default off. With {@link
 * SbarcoConcentrato} on, for the nations of the data it changes WHAT is landed (the machinery of
 * the landing stays the same):
 *
 * <ol>
 *   <li>Important targets (enemy factory, capital, victory city: read from the map) are taken only
 *       when the take (all the cargo that reaches them + the own troops already next to them win
 *       with at least the threshold of sbarco_concentrato) AND the hold (the Axis' best
 *       counterattack, Hard's estimate, against the survivors + the reinforcements of the nation
 *       that moves right after: retakes at most {@code soglia_tenuta}) are both safe.
 *   <li>Before that the landings build the network: minor targets near important ones (land
 *       distance up to {@code distanza_rete}), chosen by how much they raise the converging force
 *       on them, if they hold alone ({@code soglia_tenuta_minori}) or the exchange is in our favour
 *       (attrition).
 *   <li>Way out: the network that does not grow for {@code round_stallo} rounds unlocks the strike
 *       on the important target that can be taken.
 *   <li>The force on board gathers toward the zones with the highest network value, not the
 *       nearest.
 * </ol>
 *
 * Every choice goes to the register (type {@value #TIPO}).
 */
public final class ReteSbarchi {
  private ReteSbarchi() {}

  public static final String RESOURCE = "proplus/strategia/rete-sbarchi.json";
  public static final String TENUTA_KEY = "Pro+ rete sbarchi tenuta: ";
  static final String TIPO = "rete_sbarchi";

  /** The data file. */
  record Config(
      boolean diDefault,
      List<String> nazioni,
      Map<String, String> rinforzo,
      double sogliaTenuta,
      double sogliaTenutaMinori,
      int distanzaRete,
      double pesoDistanza2,
      int roundStallo,
      double crescitaMinima,
      int attesaMassima,
      double sogliaEsposizione) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = ReteSbarchi.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello step RETE DI SBARCHI non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final List<String> nations = new ArrayList<>();
      v(o, "nazioni").getAsJsonArray().forEach(e -> nations.add(e.getAsString()));
      final Map<String, String> next = new LinkedHashMap<>();
      v(o, "rinforzo")
          .getAsJsonObject()
          .entrySet()
          .forEach(e -> next.put(e.getKey(), e.getValue().getAsString()));
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          v(o, "acceso_di_default").getAsBoolean(),
          List.copyOf(nations),
          Map.copyOf(next),
          v(p, "soglia_tenuta").getAsDouble(),
          v(p, "soglia_tenuta_minori").getAsDouble(),
          v(p, "distanza_rete").getAsInt(),
          v(p, "peso_distanza_2").getAsDouble(),
          v(p, "round_stallo").getAsInt(),
          v(p, "crescita_minima_pct").getAsDouble(),
          v(p, "attesa_massima").getAsInt(),
          p.has("soglia_esposizione") ? v(p, "soglia_esposizione").getAsDouble() : 100);
    }

    private static JsonElement v(final JsonObject o, final String key) {
      final JsonElement e = o.get(key);
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  // ============================================================================== activation

  /** On for {@code player}: sbarco_concentrato on, the switch on, a nation of the data. */
  static boolean attiva(final GameState data, @Nullable final GamePlayer player) {
    if (player == null || !Config.get().nazioni().contains(player.getName())) {
      return false;
    }
    // sbarco_concentrato's switch for the alliance and this one: for the nations of this data the
    // concentrated landing works even outside the nations of p6.json
    return data != null
        && Stratega.gioca(data, player)
        && ProPlusSettings.allianceOf(data, player)
            .map(
                a ->
                    StrategaInterruttori.SBARCO_CONCENTRATO.acceso(data.getProperties(), a)
                        && StrategaInterruttori.RETE_SBARCHI.acceso(data.getProperties(), a))
            .orElse(false);
  }

  /** The hold threshold of {@code player}'s alliance: the game's property, else the data's. */
  static double sogliaTenuta(final GameState data, final GamePlayer player) {
    return ProPlusSettings.allianceOf(data, player)
        .map(a -> sogliaTenuta(data.getProperties(), a))
        .orElse(Config.get().sogliaTenuta());
  }

  static double sogliaTenuta(final GameProperties props, final String alliance) {
    if (props.get(TENUTA_KEY + alliance) instanceof String s && !s.isBlank()) {
      try {
        final double v = Double.parseDouble(s.strip());
        if (v >= 0 && v <= 100) {
          return v;
        }
      } catch (final NumberFormatException e) {
        // the data's value
      }
    }
    return Config.get().sogliaTenuta();
  }

  /** Writes the hold threshold of {@code alliance} (null = the data's). */
  public static void setTenuta(
      final GameProperties props, final String alliance, @Nullable final Double pct) {
    props.set(TENUTA_KEY + alliance, (Serializable) null);
    if (pct != null) {
      props.set(TENUTA_KEY + alliance, String.valueOf(pct));
    }
  }

  // ============================================================================== pure rules

  /** An important target: a factory, a capital or a victory city (from the map). */
  static boolean importante(final Territory t) {
    if (t.isWater()) {
      return false;
    }
    final Optional<TerritoryAttachment> ta = TerritoryAttachment.get(t);
    if (ta.map(TerritoryAttachment::isCapital).orElse(false)
        || ta.map(TerritoryAttachment::getVictoryCity).orElse(0) > 0) {
      return true;
    }
    return t.anyUnitsMatch(Matches.unitCanProduceUnits().and(Matches.unitIsInfrastructure()));
  }

  /** What a candidate is, for the rule. */
  enum Esito {
    PRESA_STABILE,
    PRESA_STALLO,
    NODO,
    RINVIO,
    ESPOSTA,
    RIPRESA,
    SCARTO
  }

  /**
   * The rule for one candidate (pure): an important target is taken if it wins and holds, or if it
   * wins and the network is stalled, else deferred; a minor one is a network node if it wins, has
   * network value and holds alone or trades in our favour.
   */
  static Esito valuta(
      final boolean importante,
      final double vittoria,
      final double sogliaVittoria,
      final double ripresa,
      final double sogliaTenuta,
      final boolean stallo,
      final double valoreRete,
      final double sogliaMinori,
      final double tuvSwing) {
    if (vittoria < sogliaVittoria) {
      return Esito.SCARTO;
    }
    if (importante) {
      if (ripresa <= sogliaTenuta) {
        return Esito.PRESA_STABILE;
      }
      return stallo ? Esito.PRESA_STALLO : Esito.RINVIO;
    }
    if (valoreRete <= 0) {
      return Esito.SCARTO;
    }
    return ripresa <= sogliaMinori || tuvSwing > 0 ? Esito.NODO : Esito.SCARTO;
  }

  /**
   * The transports after the landing (pure, correction of 15/12): a landing that the rule keeps
   * becomes {@link Esito#ESPOSTA} (not landed) if the enemy beats its transports, with every escort
   * that can reach their unload zones, more than {@code sogliaEsposizione}. The take of the stall
   * (the way out) is not touched.
   */
  static Esito esposta(final Esito e, final double esposizione, final double sogliaEsposizione) {
    if ((e == Esito.PRESA_STABILE || e == Esito.NODO) && esposizione > sogliaEsposizione) {
      return Esito.ESPOSTA;
    }
    return e;
  }

  /**
   * FORZA STABILE (pure): a landing kept by the stall or by the exchange becomes {@link
   * Esito#RIPRESA} (not made) if the Axis retakes it more than {@code soglia}, unless the target is
   * a capital.
   */
  static Esito ripresa(
      final Esito e, final double ripresa, final double soglia, final boolean capitale) {
    return (e == Esito.PRESA_STALLO || e == Esito.NODO) && ripresa > soglia && !capitale
        ? Esito.RIPRESA
        : e;
  }

  /** Step SBARCHI ESPOSTI: the switch {@code sbarchi_esposti} on for {@code player}'s alliance. */
  static boolean sbarchiEsposti(final GameState data, final GamePlayer player) {
    return ProPlusSettings.allianceOf(data, player)
        .map(a -> StrategaInterruttori.SBARCHI_ESPOSTI.acceso(data.getProperties(), a))
        .orElse(false);
  }

  /** The stall of the network (pure): growth below the minimum for {@code rounds} rounds. */
  static final class Stato {
    double massimo = -1;
    int senzaCrescita;
    int round = -1;
    double ultima;

    /** FORZA STABILE: the targets of the turn that would be retaken at once. */
    final Set<String> riprese = new HashSet<>();

    /** TIENI TESTA: the garrisons and reinforcements of the bridgeheads this round (ids). */
    final Set<String> tenuta = new HashSet<>();

    /** AVANZATA IN MASSA: the ids of the units of the turn's mass attack. */
    final Set<String> avanzata = new HashSet<>();

    /** PARTENZA DIFESA: the ids of the guards of the places left this round. */
    final Set<String> guardie = new HashSet<>();

    boolean stallo(final int rounds) {
      return massimo > 0 && senzaCrescita >= rounds;
    }

    /** Records the measure of round {@code r} (once per round). */
    void misura(final int r, final double valore, final double crescitaMinimaPct) {
      if (r == round) {
        return;
      }
      round = r;
      ultima = valore;
      if (massimo < 0) {
        massimo = valore;
        senzaCrescita = 0;
        return;
      }
      if (valore > massimo * (1 + crescitaMinimaPct / 100.0) && valore > massimo) {
        massimo = valore;
        senzaCrescita = 0;
      } else {
        senzaCrescita++;
      }
    }
  }

  // =========================================================================== measures

  /**
   * Land distances from {@code from} up to {@code max}, through land that is not neutral and not
   * impassable (the target itself is the start).
   */
  static Map<Territory, Integer> distanzeTerra(
      final GameState data, final Territory from, final int max) {
    final Map<Territory, Integer> out = new LinkedHashMap<>();
    final Deque<Territory> queue = new ArrayDeque<>();
    out.put(from, 0);
    queue.add(from);
    while (!queue.isEmpty()) {
      final Territory x = queue.poll();
      final int d = out.get(x);
      if (d >= max) {
        continue;
      }
      for (final Territory n : data.getMap().getNeighbors(x, Matches.territoryIsLand())) {
        if (!out.containsKey(n)
            && !ProUtils.isNeutralLand(n)
            && !TerritoryAttachment.get(n)
                .map(TerritoryAttachment::getIsImpassable)
                .orElse(false)) {
          out.put(n, d + 1);
          queue.add(n);
        }
      }
    }
    return out;
  }

  static boolean combattente(final Unit u) {
    return Matches.unitIsLand().test(u)
        && Matches.unitIsNotInfrastructure().test(u)
        && u.getUnitAttachment().getAttack(u.getOwner()) > 0;
  }

  /**
   * The converging force on {@code target} (TUV): land units of {@code nations} that can attack it
   * in one move from land held by {@code player}'s side within {@code distanza_rete} (next to it:
   * all; farther: only those that move that far, weighted {@code peso_distanza_2}).
   */
  static double convergenza(
      final ProData proData, final Set<GamePlayer> nations, final Territory target) {
    final Config cfg = Config.get();
    final GamePlayer player = proData.getPlayer();
    double out = 0;
    for (final var e : distanzeTerra(proData.getData(), target, cfg.distanzaRete()).entrySet()) {
      final int d = e.getValue();
      final Territory x = e.getKey();
      if (d == 0 || x.getOwner().isNull() || !player.isAllied(x.getOwner())) {
        continue;
      }
      for (final Unit u : x.getUnits()) {
        if (nations.contains(u.getOwner())
            && combattente(u)
            && Portata.movimento(proData.getData(), u, x) >= d) {
          out +=
              proData.getUnitValueMap().getInt(u.getType()) * (d == 1 ? 1.0 : cfg.pesoDistanza2());
        }
      }
    }
    return out;
  }

  /** The nations of the network of {@code player}: itself and the one that reinforces it. */
  static Set<GamePlayer> nazioniRete(final GameState data, final GamePlayer player) {
    final Set<GamePlayer> out = new LinkedHashSet<>();
    out.add(player);
    rinforzo(data, player).ifPresent(out::add);
    return out;
  }

  static Optional<GamePlayer> rinforzo(final GameState data, final GamePlayer player) {
    final String name = Config.get().rinforzo().get(player.getName());
    if (name == null) {
      return Optional.empty();
    }
    return Optional.ofNullable(data.getPlayerList().getPlayerId(name))
        .filter(p -> !p.isNull() && player.isAllied(p));
  }

  /** The important targets of {@code player} on the map (valid targets of sbarco_concentrato). */
  static List<Territory> bersagliImportanti(final GameState data, final GamePlayer player) {
    return data.getMap().getTerritories().stream()
        .filter(t -> SbarcoConcentrato.bersaglioValido(player, t) && importante(t))
        .sorted(Comparator.comparing(Territory::getName))
        .toList();
  }

  /** The network's size: the converging force on every important target, summed. */
  static double misuraRete(final ProData proData) {
    final GamePlayer player = proData.getPlayer();
    final Set<GamePlayer> nations = nazioniRete(proData.getData(), player);
    double out = 0;
    for (final Territory t : bersagliImportanti(proData.getData(), player)) {
      out += convergenza(proData, nations, t);
    }
    return out;
  }

  /**
   * The network value of a minor target: Hard's value of every important target within {@code
   * distanza_rete} by land (next to it: full; farther: {@code peso_distanza_2}).
   */
  static double valoreRete(final ProData proData, final Territory m) {
    final Config cfg = Config.get();
    final GamePlayer player = proData.getPlayer();
    // step PRESSIONE A OVEST (rete_pesata): weighted key targets, decaying distance
    final boolean pesata = PressioneOvest.pesata(proData.getData(), player);
    final int max = pesata ? PressioneOvest.Config.get().distanzaMassima() : cfg.distanzaRete();
    double out = 0;
    for (final var e : distanzeTerra(proData.getData(), m, max).entrySet()) {
      final Territory i = e.getKey();
      if (e.getValue() == 0 || !SbarcoConcentrato.bersaglioValido(player, i) || !importante(i)) {
        continue;
      }
      out +=
          pesata
              ? SbarcoConcentrato.valore(proData, player, i)
                  * PressioneOvest.peso(i.getName())
                  * PressioneOvest.fattoreDistanza(e.getValue())
              : SbarcoConcentrato.valore(proData, player, i)
                  * (e.getValue() == 1 ? 1.0 : cfg.pesoDistanza2());
    }
    return out;
  }

  /** The value of a target for the gathering: its own value + its network value. */
  static double valoreRaduno(final ProData proData, final Territory t) {
    return SbarcoConcentrato.valore(proData, proData.getPlayer(), t) * pesoProprio(proData, t)
        + valoreRete(proData, t)
        + FronteRusso.premio(proData.getData(), proData.getPlayer(), t);
  }

  /**
   * Step PRESSIONE A OVEST: the weight of an important target itself (1 without rete_pesata or for
   * a minor one).
   */
  static double pesoProprio(final ProData proData, final Territory t) {
    return PressioneOvest.pesata(proData.getData(), proData.getPlayer()) && importante(t)
        ? PressioneOvest.peso(t.getName())
        : 1.0;
  }

  /**
   * The own troops that join the strike on {@code t} from the land next to it: land units with
   * attack, movement left, in own or allied land that is not a capital nor has a factory (the
   * garrison stays).
   */
  static List<Unit> confinanti(final GameState data, final GamePlayer player, final Territory t) {
    final List<Unit> out = new ArrayList<>();
    for (final Territory x : data.getMap().getNeighbors(t, Matches.territoryIsLand())) {
      if (x.getOwner().isNull()
          || !player.isAllied(x.getOwner())
          || importante(x)
          || ProUtils.isNeutralLand(x)) {
        continue;
      }
      x.getUnits().stream()
          .filter(u -> u.isOwnedBy(player) && combattente(u))
          .filter(u -> u.getMovementLeft().intValue() >= 1)
          .filter(Matches.unitIsBeingTransported().negate())
          .sorted(Comparator.comparing(u -> u.getId().toString()))
          .forEach(out::add);
    }
    return out;
  }

  /**
   * The reinforcement of the nation that moves right after (approximation of what it can bring in
   * its turn): its land units next to {@code t} on allied land, the cargo of its loaded transports
   * within 2 free sea moves of an unload zone of {@code t}, 2 land units from a coastal territory
   * of its own for each of its empty transports there.
   */
  static List<Unit> rinforzi(final GameState data, final GamePlayer player, final Territory t) {
    final Optional<GamePlayer> next = rinforzo(data, player);
    if (next.isEmpty()) {
      return List.of();
    }
    final GamePlayer uk = next.get();
    final List<Unit> out = new ArrayList<>();
    // AVANZATA PRUDENTE: not those promised to the advance elsewhere (switch off: none)
    final Set<String> booked = AvanzataMassa.prenotateAltrove(data, player, t);
    for (final Territory x : data.getMap().getNeighbors(t, Matches.territoryIsLand())) {
      if (!x.getOwner().isNull() && player.isAllied(x.getOwner())) {
        x.getUnits().stream()
            .filter(u -> u.isOwnedBy(uk) && combattente(u))
            .filter(u -> !booked.contains(u.getId().toString()))
            .forEach(out::add);
      }
    }
    final List<Territory> unload =
        data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream()
            .filter(SbarcoConcentrato.libera(uk))
            .toList();
    if (unload.isEmpty()) {
      return out;
    }
    final Set<Territory> zones =
        SbarcoConcentrato.distanze(data, unload, 2, SbarcoConcentrato.libera(uk)).keySet();
    final Set<Unit> used = new HashSet<>(out);
    for (final Territory z : zones) {
      for (final Unit tr : z.getUnits()) {
        if (!tr.isOwnedBy(uk) || !Matches.unitIsSeaTransport().test(tr)) {
          continue;
        }
        if (!tr.getTransporting().isEmpty()) {
          tr.getTransporting().stream().filter(used::add).forEach(out::add);
          continue;
        }
        int room = 2;
        for (final Territory b : data.getMap().getNeighbors(z, Matches.territoryIsLand())) {
          if (!b.isOwnedBy(uk)) {
            continue;
          }
          for (final Unit u : b.getUnits()) {
            if (room > 0
                && u.isOwnedBy(uk)
                && combattente(u)
                && !booked.contains(u.getId().toString())
                && used.add(u)) {
              out.add(u);
              room--;
            }
          }
        }
      }
    }
    return out;
  }

  // ============================================================================== choice

  /** The chosen landing with the rule that chose it. */
  record Scelta(
      SbarcoConcentrato.Stima stima,
      Esito esito,
      double vittoria,
      double ripresa,
      double valoreRete,
      List<Unit> confinanti,
      JsonObject riga,
      List<Unit> rinforzi) {}

  /**
   * Among the estimates of the turn, the landing of the network (empty: no landing in force). The
   * important targets that win and do not hold are written as deferred.
   */
  static Optional<Scelta> scegli(
      final ProData proData,
      final ProOddsCalculator calc,
      final List<SbarcoConcentrato.Stima> est,
      final Function<SbarcoConcentrato.Stima, List<Unit>> cargoOf,
      final ToDoubleFunction<SbarcoConcentrato.Stima> esposizione,
      final Stato st,
      final double sogliaVittoria,
      final JsonObject ctx) {
    final Config cfg = Config.get();
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final double holdMax = sogliaTenuta(data, player);
    // step CATENA DI SBARCHI: the stall = real failed attempts in the sector
    final boolean catena = CatenaSbarchi.attiva(data, player);
    final boolean esposti = sbarchiEsposti(data, player);
    // step PRESSIONE A OVEST (rete_pesata): the takes ranked by weighted value
    final boolean pesata = PressioneOvest.pesata(data, player);
    final boolean stalled =
        catena ? CatenaSbarchi.stallo(data, player) : st.stallo(cfg.roundStallo());
    // step CATENA (catena 2): the nodes' hold threshold of the chain (50%, or 33% in the variant)
    final double minori =
        catena ? CatenaSbarchi.sogliaNodi(data, player) : cfg.sogliaTenutaMinori();
    final Set<GamePlayer> axis = new LinkedHashSet<>();
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      if (!p.equals(player) && player.isAtWar(p)) {
        axis.add(p);
      }
    }
    st.riprese.clear();
    final List<Scelta> ok = new ArrayList<>();
    final JsonArray all = new JsonArray();
    for (final SbarcoConcentrato.Stima s : est) {
      final Territory t = data.getMap().getTerritoryOrNull(s.bersaglio());
      if (t == null || s.unita() <= 0) {
        continue;
      }
      final boolean imp = importante(t);
      final List<Unit> cargo = new ArrayList<>(cargoOf.apply(s));
      final List<Unit> join = new ArrayList<>(imp ? confinanti(data, player, t) : List.of());
      // TIENI TESTA: the garrison of a bridgehead does not join the strike
      join.removeIf(u -> st.tenuta.contains(u.getId().toString()));
      final List<Unit> attackers = new ArrayList<>(cargo);
      attackers.addAll(join);
      final List<Unit> defenders = t.getMatches(Matches.enemyUnit(player));
      double win;
      double swing;
      List<Unit> survivors;
      if (defenders.stream().noneMatch(Matches.unitIsNotInfrastructure())) {
        win = attackers.isEmpty() ? 0 : 100;
        swing = 0;
        survivors = attackers;
      } else {
        final ProBattleResult r =
            calc.calculateBattleResults(proData, t, attackers, defenders, List.of());
        win = r.getWinPercentage();
        swing = r.getTuvSwing();
        survivors = r.getAverageAttackersRemaining().stream().filter(Matches.unitIsLand()).toList();
      }
      // FRONTE RUSSO: and the way to the eastern ally (switch off: 0)
      final double net = imp ? 0 : valoreRete(proData, t) + FronteRusso.premio(data, player, t);
      double back = 100;
      final JsonObject row = new JsonObject();
      List<Unit> booked = List.of();
      if (win >= sogliaVittoria && (imp || net > 0)) {
        if (catena) {
          // step CATENA (catena 2): the hold at the counterattack, with the allied reinforcements
          // that move before it (booked if the landing is made)
          final CatenaSbarchi.Tenuta h =
              CatenaSbarchi.tenuta(proData, calc, t, new LinkedHashSet<>(survivors), axis, row);
          back = h.ripresa();
          booked = h.rinforzi();
          row.addProperty("rinforzi", booked.size());
        } else {
          final List<Unit> hold = new ArrayList<>(survivors);
          final List<Unit> uk = rinforzi(data, player, t);
          hold.addAll(uk);
          back = PonteConcentrato.contrattacco(proData, calc, t, hold, axis, row)[1];
          row.addProperty("rinforzi", uk.size());
          // AEREI SULLA SPIAGGIA: the allied planes that land there before the enemy moves, only
          // where the troops alone do not hold
          if (back > (imp ? holdMax : minori)) {
            final List<Unit> planes = AereiSpiaggia.previsti(proData, calc, t);
            if (!planes.isEmpty()) {
              row.addProperty("ripresa_senza_aerei_pct", AlleatiR5.round1(back));
              row.add("aerei_alleati", TrasportiProtetti.perTipo(planes));
              hold.addAll(planes);
              back = PonteConcentrato.contrattacco(proData, calc, t, hold, axis, row)[1];
            }
          }
        }
      }
      // FORZA STABILE: no landing the Axis retakes at once, but for a capital; every landing, the
      // stall's too, only if the escort covers it
      final boolean coperti = ForzaStabile.attiva(data, player);
      final Esito e1 =
          valuta(
              imp,
              win,
              sogliaVittoria,
              back,
              holdMax,
              stalled,
              net,
              FronteRusso.sogliaRipresa(data, player, t, minori),
              swing);
      final boolean capital =
          TerritoryAttachment.get(t).map(TerritoryAttachment::isCapital).orElse(false);
      final double maxBack =
          FronteRusso.sogliaRipresa(data, player, t, ForzaStabile.Config.get().sogliaRipresa());
      final Esito e0 = coperti ? ripresa(e1, back, maxBack, capital) : e1;
      // also the ones the rule drops by itself: they must not come back after the wait
      if (coperti && !capital && back > maxBack && win >= sogliaVittoria && (imp || net > 0)) {
        st.riprese.add(t.getName());
      }
      // the transports: only for a landing the rule keeps (one more battle estimate)
      final double exposed =
          e0 == Esito.PRESA_STABILE || e0 == Esito.NODO || (coperti && e0 == Esito.PRESA_STALLO)
              ? esposizione.applyAsDouble(s)
              : 0;
      // step CATENA (catena 3) and step SBARCHI ESPOSTI (sbarchi_esposti, alone): a landing that
      // holds is made even if its transports are exposed (run 18/12: ~5 US landings per game that
      // won and held, 14-16 units, were blocked only by the transports)
      final boolean holds = back <= (imp ? holdMax : minori);
      final boolean ignore = (catena || esposti) && holds && !coperti;
      final Esito e =
          coperti
              ? (exposed
                      > FronteRusso.sogliaTrasporti(
                          data, player, t, ForzaStabile.Config.get().sogliaSbarco())
                  ? Esito.ESPOSTA
                  : e0)
              : ignore ? e0 : esposta(e0, exposed, cfg.sogliaEsposizione());
      row.addProperty(
          "esposizione_ignorata", ignore && e0 != esposta(e0, exposed, cfg.sogliaEsposizione()));
      row.addProperty("territorio", t.getName());
      row.addProperty("importante", imp);
      row.addProperty("esito", e.name());
      row.addProperty("vittoria_pct", AlleatiR5.round1(win));
      row.addProperty("unita_carico", cargo.size());
      row.addProperty("unita_confinanti", join.size());
      row.addProperty("ripresa_asse_pct", AlleatiR5.round1(back));
      row.addProperty("valore", AlleatiR5.round1(s.valore()));
      row.addProperty("valore_rete", AlleatiR5.round1(net));
      row.addProperty("tuv_swing", AlleatiR5.round1(swing));
      row.addProperty("trasporti_esposti_pct", AlleatiR5.round1(exposed));
      all.add(row);
      if (e == Esito.PRESA_STABILE || e == Esito.PRESA_STALLO || e == Esito.NODO) {
        ok.add(new Scelta(s, e, win, back, net, join, row, booked));
      }
    }
    if (ok.isEmpty()) {
      FronteRusso.nessunoSbarco(data, player, all);
    }
    final JsonObject base = ctx.deepCopy();
    base.add("candidati_rete", all);
    base.addProperty("soglia_tenuta", holdMax);
    base.addProperty("soglia_esposizione", cfg.sogliaEsposizione());
    base.addProperty("stallo", stalled);
    base.addProperty("misura_rete", AlleatiR5.round1(st.ultima));
    // first the stable takes (value), then the takes of the stall, then the nodes (network value)
    final Optional<Scelta> best =
        ok.stream()
            .min(
                Comparator.comparingInt((Scelta c) -> c.esito().ordinal())
                    .thenComparingDouble(
                        c ->
                            c.esito() == Esito.NODO
                                ? -c.valoreRete() - c.stima().valore()
                                : -c.stima().valore()
                                    * (pesata ? PressioneOvest.peso(c.stima().bersaglio()) : 1.0))
                    .thenComparing(c -> c.stima().bersaglio()));
    for (final JsonElement x : all) {
      final JsonObject r = x.getAsJsonObject();
      if (Esito.RINVIO.name().equals(r.get("esito").getAsString())) {
        final JsonObject row = base.deepCopy();
        row.addProperty("bersaglio", r.get("territorio").getAsString());
        row.addProperty("vittoria_pct", r.get("vittoria_pct").getAsDouble());
        row.addProperty("ripresa_asse_pct", r.get("ripresa_asse_pct").getAsDouble());
        registra(
            data,
            player,
            "RETE_RINVIO",
            "bersaglio importante preso ma non tenuto (l'Asse lo riprende oltre la soglia): si"
                + " costruisce la rete",
            row);
      } else if (Esito.RIPRESA.name().equals(r.get("esito").getAsString())) {
        final JsonObject row = base.deepCopy();
        row.addProperty("bersaglio", r.get("territorio").getAsString());
        row.addProperty("vittoria_pct", r.get("vittoria_pct").getAsDouble());
        row.addProperty("ripresa_asse_pct", r.get("ripresa_asse_pct").getAsDouble());
        ForzaStabile.registra(
            data,
            player,
            "FORZA_STABILE_RIPRESA",
            "lo sbarco vince ma l'Asse lo riprenderebbe subito: si aspetta piu' forza o un altro"
                + " bersaglio",
            row);
      } else if (Esito.ESPOSTA.name().equals(r.get("esito").getAsString())) {
        final JsonObject row = base.deepCopy();
        row.addProperty("bersaglio", r.get("territorio").getAsString());
        row.addProperty("vittoria_pct", r.get("vittoria_pct").getAsDouble());
        row.addProperty("trasporti_esposti_pct", r.get("trasporti_esposti_pct").getAsDouble());
        registra(
            data,
            player,
            "RETE_ESPOSTA",
            "lo sbarco lascerebbe i trasporti esposti (il nemico li batte anche con tutta la scorta"
                + " che arriva): si sceglie un altro sbarco o si aspetta",
            row);
      }
    }
    if (best.isEmpty()) {
      return Optional.empty();
    }
    final Scelta c = best.get();
    final JsonObject row = base.deepCopy();
    row.addProperty("bersaglio", c.stima().bersaglio());
    final String code =
        switch (c.esito()) {
          case PRESA_STABILE -> "RETE_PRESA_STABILE";
          case PRESA_STALLO -> "RETE_PRESA_STALLO";
          default -> "RETE_NODO";
        };
    registra(
        data,
        player,
        code,
        switch (c.esito()) {
          case PRESA_STABILE ->
              "bersaglio importante: presa e tenuta sicure (convergenza da mare e da terra)";
          case PRESA_STALLO ->
              "la rete non cresce da " + cfg.roundStallo() + " round: si colpisce comunque";
          default -> "nodo della rete: avvicina la forza ai bersagli importanti";
        },
        row);
    return Optional.of(
        new Scelta(
            c.stima(),
            c.esito(),
            c.vittoria(),
            c.ripresa(),
            c.valoreRete(),
            c.confinanti(),
            row,
            c.rinforzi()));
  }

  /** Measures the network at the first combat move of the round and writes it. */
  static void aggiorna(final ProData proData, final Stato st) {
    final GameState data = proData.getData();
    final int round = data.getSequence().getRound();
    if (st.round == round) {
      return;
    }
    final Config cfg = Config.get();
    final double m = misuraRete(proData);
    st.misura(round, m, cfg.crescitaMinima());
    final JsonObject row = new JsonObject();
    row.addProperty("misura_rete", AlleatiR5.round1(m));
    row.addProperty("massimo", AlleatiR5.round1(st.massimo));
    row.addProperty("round_senza_crescita", st.senzaCrescita);
    row.addProperty("stallo", st.stallo(cfg.roundStallo()));
    row.addProperty("bersagli_importanti", bersagliImportanti(data, proData.getPlayer()).size());
    registra(
        data,
        proData.getPlayer(),
        "RETE_STATO",
        "forza convergente sui bersagli importanti (TUV, nazione + rinforzo)",
        row);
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
