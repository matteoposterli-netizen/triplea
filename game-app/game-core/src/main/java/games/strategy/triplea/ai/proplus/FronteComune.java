package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.attachments.UnitAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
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
import javax.annotation.Nullable;

/**
 * Step FRONTE COMUNE (22/12, Matteo): the USA and the United Kingdom on one western front. Switch
 * {@code fronte_comune}, off, in no box.
 *
 * <ul>
 *   <li><b>US purchase</b> (replaces every other order of the USA): transports up to the round's
 *       target (5 ready to sail at round 4, then 3 more a turn up to 10, bought again when sunk),
 *       one escort ship a turn while the own escort is under {@code scorta_usa}, one plane a turn
 *       up to the air force of the data (then no more planes), every PU left in land units in
 *       pairs: infantry + artillery while the joint escort near London is under {@code
 *       scorta_comune}, infantry + armour once it is there.
 *   <li><b>UK purchase</b> (before the other orders): {@code quota_ovest} of the PUs to the western
 *       front, one escort ship while the joint escort is short (placed at London if its zone is not
 *       exposed, else in Canada), the rest of the share in land units at London; the other share
 *       stays Hard's.
 *   <li><b>UK escort</b> (non-combat): the loaded US convoys the realistic enemy attack beats by
 *       more than {@code soglia_rischio} get the British ships that make them hold.
 * </ul>
 *
 * The base (London or Gibraltar) and the direction are not fixed: the concentrated landing chooses
 * them by value and safety. Every decision writes a row (tipo {@code fronte_comune}). Never throws.
 */
public final class FronteComune {
  private FronteComune() {}

  public static final String RESOURCE = "proplus/strategia/fronte-comune.json";
  static final String TIPO = "fronte_comune";

  record Config(
      String usa,
      String regnoUnito,
      TreeMap<Integer, Integer> trasportiPerRound,
      int trasportiMassimi,
      int maxTrasportiTurno,
      LinkedHashMap<String, Integer> aereiUsa,
      int maxAereiTurno,
      int scortaUsa,
      int scortaComune,
      int maxScortaTurno,
      List<String> terraSenzaScorta,
      List<String> terraConScorta,
      String fabbricaUsa,
      List<String> piazzamentoUsa,
      double quotaOvest,
      List<String> piazzamentoNaviUk,
      String fabbricaTruppeUk,
      String zonaBase,
      int raggioBase,
      double sogliaRischio,
      int maxGruppiScorta,
      double quotaPianoUsa) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = FronteComune.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File dello step FRONTE COMUNE non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final JsonObject p = o.getAsJsonObject("parametri");
      final TreeMap<Integer, Integer> transports = new TreeMap<>();
      v(p, "trasporti_per_round")
          .getAsJsonObject()
          .entrySet()
          .forEach(e -> transports.put(Integer.parseInt(e.getKey()), e.getValue().getAsInt()));
      final LinkedHashMap<String, Integer> planes = new LinkedHashMap<>();
      v(p, "aerei_usa")
          .getAsJsonObject()
          .entrySet()
          .forEach(e -> planes.put(e.getKey(), e.getValue().getAsInt()));
      return new Config(
          v(o, "usa").getAsString(),
          v(o, "regno_unito").getAsString(),
          transports,
          v(p, "trasporti_massimi").getAsInt(),
          v(p, "max_trasporti_turno").getAsInt(),
          planes,
          v(p, "max_aerei_turno").getAsInt(),
          v(p, "scorta_usa").getAsInt(),
          v(p, "scorta_comune").getAsInt(),
          v(p, "max_scorta_turno").getAsInt(),
          strings(v(p, "terra_senza_scorta")),
          strings(v(p, "terra_con_scorta")),
          v(p, "fabbrica_usa").getAsString(),
          strings(v(p, "piazzamento_usa")),
          v(p, "quota_ovest").getAsDouble(),
          strings(v(p, "piazzamento_navi_uk")),
          v(p, "fabbrica_truppe_uk").getAsString(),
          v(p, "zona_base").getAsString(),
          v(p, "raggio_base").getAsInt(),
          v(p, "soglia_rischio").getAsDouble(),
          v(p, "max_gruppi_scorta").getAsInt(),
          v(p, "quota_piano_usa").getAsDouble());
    }

    private static List<String> strings(final JsonElement e) {
      final List<String> out = new ArrayList<>();
      e.getAsJsonArray().forEach(x -> out.add(x.getAsString()));
      return List.copyOf(out);
    }

    private static JsonElement v(final JsonObject o, final String key) {
      final JsonElement e = o.get(key);
      return e.isJsonObject() && e.getAsJsonObject().has("valore")
          ? e.getAsJsonObject().get("valore")
          : e;
    }
  }

  /** {@code fronte_comune} on for {@code player} (the USA or the UK of the data, Pro+). */
  static boolean attivo(@Nullable final GameState data, @Nullable final GamePlayer player) {
    if (data == null || player == null) {
      return false;
    }
    final Config c = Config.get();
    if (!player.getName().equals(c.usa()) && !player.getName().equals(c.regnoUnito())) {
      return false;
    }
    return Stratega.gioca(data, player)
        && ProPlusSettings.allianceOf(data, player)
            .map(a -> StrategaInterruttori.FRONTE_COMUNE.acceso(data.getProperties(), a))
            .orElse(false);
  }

  // ============================================================================ pure rules

  /** The transports to own at the end of {@code round}'s purchase. */
  static int obiettivoTrasporti(final Config c, final int round) {
    final Map.Entry<Integer, Integer> e = c.trasportiPerRound().floorEntry(round);
    final int target = e == null ? 0 : e.getValue();
    return Math.min(c.trasportiMassimi(), target);
  }

  /** Transports to buy: the gap to the target, at most {@code max} a turn. */
  static int trasportiDaComprare(final int target, final int owned, final int max) {
    return Math.max(0, Math.min(max, target - owned));
  }

  /**
   * The planes to buy (types in the data's order, the first still under its count first), at most
   * {@code max}.
   */
  static List<String> aereiDaComprare(
      final Map<String, Integer> wanted, final Map<String, Integer> owned, final int max) {
    final List<String> out = new ArrayList<>();
    final Map<String, Integer> have = new HashMap<>(owned);
    while (out.size() < max) {
      String pick = null;
      for (final Map.Entry<String, Integer> e : wanted.entrySet()) {
        if (have.getOrDefault(e.getKey(), 0) < e.getValue()) {
          pick = e.getKey();
          break;
        }
      }
      if (pick == null) {
        break;
      }
      out.add(pick);
      have.merge(pick, 1, Integer::sum);
    }
    return out;
  }

  /**
   * The escort ship to buy: a carrier when the nation has none and may carry planes, a battleship
   * when the gap is at least its cost and there is none, else a destroyer.
   */
  static String naveDiScorta(
      final boolean carrierWanted, final int carriers, final int battleships, final int gap) {
    if (carrierWanted && carriers == 0) {
      return "carrier";
    }
    if (battleships == 0 && gap >= 20) {
      return "battleship";
    }
    return "destroyer";
  }

  /** The pair of land units on the transports: with the joint escort there, the attack pair. */
  static List<String> coppiaTerra(final Config c, final int jointEscort) {
    return jointEscort >= c.scortaComune() ? c.terraConScorta() : c.terraSenzaScorta();
  }

  /** UK land units at London for the western share, after the escort ship's cost. */
  static int truppeUk(final int pus, final double share, final int shipCost, final int unitCost) {
    if (unitCost <= 0) {
      return 0;
    }
    return Math.max(0, (int) Math.floor((pus * share / 100.0 - shipCost) / unitCost));
  }

  // ================================================================================ purchase

  /**
   * The orders of the joint front for the USA (replacing {@code base}) and the UK (before {@code
   * base}'s). {@code base} unchanged when off. Never throws.
   */
  public static Optional<ProPurchaseOrders> ordini(
      final ProData proData, final Optional<ProPurchaseOrders> base) {
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      if (!attivo(data, player)) {
        return base;
      }
      final Config c = Config.get();
      return player.getName().equals(c.usa())
          ? Optional.of(ordiniUsa(data, player, c))
          : Optional.of(ordiniUk(data, player, c, base));
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] FRONTE COMUNE, acquisto: " + e);
      return base;
    }
  }

  private static ProPurchaseOrders ordiniUsa(
      final GameState data, final GamePlayer player, final Config c) {
    final int round = data.getSequence().getRound();
    final Map<String, Integer> costs = Impegno.costiAcquisto(data, player);
    final List<ProPurchaseOrders.Mandatory> mandatory = new ArrayList<>();
    final JsonObject row = new JsonObject();
    // 1 transports
    final int ownedTransports =
        proprie(data, player, Matches.unitIsSeaTransportButNotCombatSeaTransport()).size();
    final int target = obiettivoTrasporti(c, round);
    final int transports = trasportiDaComprare(target, ownedTransports, c.maxTrasportiTurno());
    if (transports > 0) {
      mandatory.add(
          new ProPurchaseOrders.Mandatory(
              "trasporti", List.of("transport"), transports, c.fabbricaUsa()));
    }
    row.addProperty("trasporti_posseduti", ownedTransports);
    row.addProperty("trasporti_obiettivo", target);
    row.addProperty("trasporti_ordinati", transports);
    // 2 own escort
    final int ownEscort = scorta(data, costs, proprieScorta(data, player));
    final int joint = scortaComune(data, c, costs);
    if (ownEscort < c.scortaUsa()) {
      final String ship =
          naveDiScorta(
              true,
              proprie(data, player, Matches.unitIsCarrier()).size(),
              proprie(data, player, tipo("battleship")).size(),
              c.scortaUsa() - ownEscort);
      mandatory.add(
          new ProPurchaseOrders.Mandatory(
              "scorta", List.of(ship), Math.max(1, c.maxScortaTurno()), c.fabbricaUsa()));
      row.addProperty("nave_ordinata", ship);
    }
    row.addProperty("scorta_usa", ownEscort);
    row.addProperty("scorta_comune", joint);
    // 3 planes up to the data's air force
    final Map<String, Integer> ownedPlanes = new HashMap<>();
    for (final String t : c.aereiUsa().keySet()) {
      ownedPlanes.put(t, proprie(data, player, tipo(t)).size());
    }
    final List<String> planes = aereiDaComprare(c.aereiUsa(), ownedPlanes, c.maxAereiTurno());
    final Map<String, Integer> byType = new LinkedHashMap<>();
    planes.forEach(t -> byType.merge(t, 1, Integer::sum));
    byType.forEach(
        (t, n) -> mandatory.add(new ProPurchaseOrders.Mandatory("aerei", List.of(t), n)));
    row.add("aerei_posseduti", json(ownedPlanes));
    row.add("aerei_ordinati", json(byType));
    // 4 every PU left in land pairs
    final List<String> pair = coppiaTerra(c, joint);
    row.add("coppia_truppe", strings(pair));
    final ProPurchaseOrders orders =
        new ProPurchaseOrders(
            "fronte_comune",
            List.of(new ProPurchaseOrders.Category("truppe", 100, pair)),
            List.copyOf(mandatory),
            c.piazzamentoUsa(),
            List.of(),
            c.quotaPianoUsa());
    registra(data, player, "FRONTE_COMUNE_ACQUISTI_USA", fraseUsa(transports, planes, pair), row);
    return orders;
  }

  private static ProPurchaseOrders ordiniUk(
      final GameState data,
      final GamePlayer player,
      final Config c,
      final Optional<ProPurchaseOrders> base) {
    final Map<String, Integer> costs = Impegno.costiAcquisto(data, player);
    final int pus = player.getResources().getQuantity("PUs");
    final List<ProPurchaseOrders.Mandatory> mandatory = new ArrayList<>();
    final JsonObject row = new JsonObject();
    final int joint = scortaComune(data, c, costs);
    int shipCost = 0;
    if (joint < c.scortaComune()) {
      final String ship =
          naveDiScorta(
              false, 0, proprie(data, player, tipo("battleship")).size(), c.scortaComune() - joint);
      shipCost = costs.getOrDefault(ship, 0);
      if (shipCost > 0 && shipCost <= pus * c.quotaOvest() / 100.0) {
        mandatory.add(
            new ProPurchaseOrders.Mandatory(
                "scorta_uk", List.of(ship), Math.max(1, c.maxScortaTurno()), null));
        row.addProperty("nave_ordinata", ship);
      } else {
        shipCost = 0;
      }
    }
    final List<String> pair = coppiaTerra(c, joint);
    final int pairCost = pair.stream().mapToInt(t -> costs.getOrDefault(t, 0)).sum();
    final int unitCost = pair.isEmpty() ? 0 : Math.round(pairCost / (float) pair.size());
    final int troops = truppeUk(pus, c.quotaOvest(), shipCost, unitCost);
    if (troops > 0) {
      mandatory.add(
          new ProPurchaseOrders.Mandatory("truppe_londra", pair, troops, c.fabbricaTruppeUk()));
    }
    row.addProperty("pu", pus);
    row.addProperty("quota_ovest", c.quotaOvest());
    row.addProperty("scorta_comune", joint);
    row.addProperty("truppe_londra", troops);
    row.add("coppia_truppe", strings(pair));
    registra(
        data,
        player,
        "FRONTE_COMUNE_ACQUISTI_UK",
        "meta' del reddito al fronte ovest: "
            + (shipCost > 0 ? "una nave di scorta e " : "")
            + troops
            + " truppe a Londra",
        row);
    final List<ProPurchaseOrders.Mandatory> all = new ArrayList<>(mandatory);
    base.ifPresent(b -> all.addAll(b.mandatory()));
    return new ProPurchaseOrders(
        base.map(b -> "fronte_comune + " + b.label()).orElse("fronte_comune"),
        base.map(ProPurchaseOrders::mix).orElse(List.of()),
        List.copyOf(all),
        c.piazzamentoNaviUk(),
        base.map(ProPurchaseOrders::stagingTerritories).orElse(List.of()),
        c.quotaOvest());
  }

  private static String fraseUsa(
      final int transports, final List<String> planes, final List<String> pair) {
    return transports
        + " trasporti, "
        + planes.size()
        + " aerei, il resto in truppe ("
        + String.join(" + ", pair)
        + ")";
  }

  // ================================================================================== escort

  /**
   * UK non-combat: the loaded US convoys the enemy beats by more than the threshold get the British
   * ships (with the planes on their carriers) that make them hold, a group at a time; none moves if
   * even all the groups are not enough. Returns the units moved. Never throws.
   */
  public static Set<Unit> scortaConvogli(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Set<Unit> held) {
    final Set<Unit> moved = new LinkedHashSet<>();
    final GameState data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      final Config c = Config.get();
      if (!attivo(data, player) || !player.getName().equals(c.regnoUnito())) {
        return moved;
      }
      final GamePlayer usa = data.getPlayerList().getPlayerId(c.usa());
      if (usa == null) {
        return moved;
      }
      final Map<Territory, Integer> convoys = new LinkedHashMap<>();
      for (final Territory z : data.getMap().getTerritories()) {
        if (!z.isWater()) {
          continue;
        }
        final int cargo =
            z.getMatches(Matches.unitIsOwnedBy(usa)).stream()
                .filter(Matches.unitIsSeaTransport())
                .mapToInt(u -> u.getTransporting().size())
                .sum();
        if (cargo > 0) {
          convoys.put(z, cargo);
        }
      }
      if (convoys.isEmpty()) {
        return moved;
      }
      final Set<GamePlayer> enemies = new LinkedHashSet<>();
      for (final GamePlayer p : data.getPlayerList().getPlayers()) {
        if (!p.equals(player) && player.isAtWar(p)) {
          enemies.add(p);
        }
      }
      final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
      tm.populateEnemyAttackOptionsOfEveryEnemy(convoys.keySet(), convoys.keySet());
      final JsonArray examined = new JsonArray();
      final List<Territory> order = new ArrayList<>(convoys.keySet());
      order.sort(
          Comparator.comparingInt((Territory z) -> -convoys.get(z))
              .thenComparing(Territory::getName));
      for (final Territory z : order) {
        final JsonObject one = new JsonObject();
        one.addProperty("zona", z.getName());
        one.addProperty("unita_a_bordo", convoys.get(z));
        final List<Unit> att = ForzaSbarco.minaccia(tm, z, enemies);
        final List<Unit> def = new ArrayList<>();
        for (final Unit u : z.getUnits()) {
          if (player.isAllied(u.getOwner())
              && (Matches.unitIsSea().test(u) || Matches.unitIsAir().test(u))
              && (Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u)
                  || ForzaSbarco.copre(u.getUnitAttachment()))) {
            def.add(u);
          }
        }
        final double before = ForzaSbarco.vittoria(proData, calc, z, att, def);
        one.addProperty("vittoria_nemica_prima", Math.round(before * 10) / 10.0);
        if (before <= c.sogliaRischio()) {
          one.addProperty("esito", "coperto");
          examined.add(one);
          continue;
        }
        final Set<Unit> busy = new HashSet<>(held);
        busy.addAll(moved);
        final List<List<Unit>> groups =
            ScortaSbarco.candidati(data, player, z, busy, Set.of()).stream()
                .filter(g -> !lasciaTrasporti(g, player, dove(data, g)))
                .toList();
        final List<List<Unit>> chosen = new ArrayList<>();
        final List<Unit> withEscort = new ArrayList<>(def);
        double after = before;
        final List<List<Unit>> left = new ArrayList<>(groups);
        while (after > c.sogliaRischio() && chosen.size() < c.maxGruppiScorta()) {
          List<Unit> best = null;
          double bestWin = after;
          for (final List<Unit> g : left) {
            final List<Unit> test = new ArrayList<>(withEscort);
            test.addAll(g);
            final double w = ForzaSbarco.vittoria(proData, calc, z, att, test);
            if (w < bestWin - 1e-9) {
              bestWin = w;
              best = g;
            }
          }
          if (best == null) {
            break;
          }
          chosen.add(best);
          withEscort.addAll(best);
          left.remove(best);
          after = bestWin;
        }
        one.addProperty("vittoria_nemica_dopo", Math.round(after * 10) / 10.0);
        if (after > c.sogliaRischio() || chosen.isEmpty()) {
          one.addProperty("esito", "scorta_insufficiente");
          examined.add(one);
          continue;
        }
        final JsonObject sent = new JsonObject();
        for (final List<Unit> g : chosen) {
          for (final Unit u : muovi(data, player, del, g, z, dove(data, g))) {
            moved.add(u);
            sent.addProperty(
                u.getType().getName(),
                (sent.has(u.getType().getName()) ? sent.get(u.getType().getName()).getAsInt() : 0)
                    + 1);
          }
        }
        one.add("scorta_mandata", sent);
        one.addProperty("esito", "scortato");
        examined.add(one);
      }
      final JsonObject row = new JsonObject();
      row.add("convogli", examined);
      row.addProperty("unita_mosse", moved.size());
      registra(
          data,
          player,
          moved.isEmpty() ? "FRONTE_COMUNE_SCORTA_NESSUNA" : "FRONTE_COMUNE_SCORTA",
          moved.isEmpty()
              ? "nessun convoglio USA esposto che le navi inglesi possano coprire"
              : "le navi inglesi coprono i convogli USA carichi esposti",
          row);
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] FRONTE COMUNE, scorta: " + e);
    }
    return moved;
  }

  /** Whether the group leaves own transports alone in its zone (they keep their escort). */
  private static boolean lasciaTrasporti(
      final List<Unit> group, final GamePlayer player, @Nullable final Territory from) {
    if (from == null) {
      return false;
    }
    final boolean transports =
        from.getUnits().stream()
            .anyMatch(
                u ->
                    u.isOwnedBy(player)
                        && Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u));
    if (!transports) {
      return false;
    }
    return from.getUnits().stream()
        .filter(
            u ->
                u.isOwnedBy(player)
                    && Matches.unitIsSea().test(u)
                    && !Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u))
        .allMatch(group::contains);
  }

  private static List<Unit> muovi(
      final GameState data,
      final GamePlayer player,
      final IMoveDelegate del,
      final List<Unit> group,
      final Territory z,
      @Nullable final Territory from) {
    final List<Unit> arrived = new ArrayList<>();
    if (from == null) {
      return arrived;
    }
    if (from.equals(z)) {
      return List.copyOf(group);
    }
    final Optional<Route> r =
        data.getMap().getRoute(from, z, ProMatches.territoryCanMoveSeaUnitsThrough(player, false));
    if (r.isEmpty()) {
      return arrived;
    }
    final List<Unit> ships = group.stream().filter(Matches.unitIsSea()).toList();
    final List<Unit> planes = group.stream().filter(Matches.unitIsAir()).toList();
    if (!ships.isEmpty() && del.performMove(new MoveDescription(ships, r.get())).isEmpty()) {
      arrived.addAll(ships);
    }
    for (final Unit p : planes) {
      if (del.performMove(new MoveDescription(List.of(p), r.get())).isEmpty()) {
        arrived.add(p);
      }
    }
    return arrived;
  }

  // ================================================================================= helpers

  /** The joint escort: every US escort unit plus the British ones near the base zone. */
  static int scortaComune(final GameState data, final Config c, final Map<String, Integer> costs) {
    final GamePlayer usa = data.getPlayerList().getPlayerId(c.usa());
    final GamePlayer uk = data.getPlayerList().getPlayerId(c.regnoUnito());
    int total = 0;
    if (usa != null) {
      total += scorta(data, costs, proprieScorta(data, usa));
    }
    final Territory base = data.getMap().getTerritoryOrNull(c.zonaBase());
    if (uk != null && base != null) {
      final Set<Territory> near = zoneVicine(data, base, c.raggioBase());
      total += scorta(data, costs, proprieScorta(data, uk, near));
    }
    return total;
  }

  /** Escort units of {@code p}: covering warships and the planes at sea (on carriers). */
  private static List<Unit> proprieScorta(final GameState data, final GamePlayer p) {
    return proprieScorta(data, p, null);
  }

  private static List<Unit> proprieScorta(
      final GameState data, final GamePlayer p, @Nullable final Set<Territory> only) {
    final List<Unit> out = new ArrayList<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (!t.isWater() || (only != null && !only.contains(t))) {
        continue;
      }
      for (final Unit u : t.getMatches(Matches.unitIsOwnedBy(p))) {
        final UnitAttachment ua = u.getUnitAttachment();
        if (Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u)) {
          continue;
        }
        if ((ua.isSea() && ForzaSbarco.copre(ua)) || (ua.isAir() && ua.getCarrierCost() > 0)) {
          out.add(u);
        }
      }
    }
    return out;
  }

  private static int scorta(
      final GameState data, final Map<String, Integer> costs, final List<Unit> units) {
    return units.stream().mapToInt(u -> costs.getOrDefault(u.getType().getName(), 0)).sum();
  }

  /** The territory of the group's first unit (null if none). */
  @Nullable
  private static Territory dove(final GameState data, final List<Unit> group) {
    if (group.isEmpty()) {
      return null;
    }
    final Unit first = group.get(0);
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.getUnits().contains(first)) {
        return t;
      }
    }
    return null;
  }

  /** Sea zones within {@code max} steps of {@code base} over water. */
  static Set<Territory> zoneVicine(final GameState data, final Territory base, final int max) {
    final Map<Territory, Integer> d = new HashMap<>();
    final ArrayDeque<Territory> q = new ArrayDeque<>();
    d.put(base, 0);
    q.add(base);
    while (!q.isEmpty()) {
      final Territory t = q.poll();
      if (d.get(t) >= max) {
        continue;
      }
      for (final Territory n : data.getMap().getNeighbors(t)) {
        if (n.isWater() && !d.containsKey(n)) {
          d.put(n, d.get(t) + 1);
          q.add(n);
        }
      }
    }
    return d.keySet();
  }

  private static List<Unit> proprie(
      final GameState data,
      final GamePlayer player,
      final java.util.function.Predicate<Unit> what) {
    final List<Unit> out = new ArrayList<>();
    for (final Territory t : data.getMap().getTerritories()) {
      out.addAll(t.getMatches(Matches.unitIsOwnedBy(player).and(what)));
    }
    return out;
  }

  private static java.util.function.Predicate<Unit> tipo(final String name) {
    return u -> u.getType().getName().equals(name);
  }

  private static JsonObject json(final Map<String, Integer> m) {
    final JsonObject o = new JsonObject();
    new TreeMap<>(m).forEach(o::addProperty);
    return o;
  }

  private static JsonArray strings(final List<String> l) {
    final JsonArray a = new JsonArray();
    l.forEach(a::add);
    return a;
  }

  /**
   * 23/12: the purchase rows wait here. At purchase time the AI works on a copy of the game, and a
   * row written there opened a new diary folder (the summary then read only the last one): they are
   * written at the start of the same nation's non-combat move, on the real game.
   */
  private static final Map<String, List<Object[]>> PENDENTI = new HashMap<>();

  private static void registra(
      final GameState data,
      final GamePlayer player,
      final String code,
      final String phrase,
      final JsonObject row) {
    if (code.startsWith("FRONTE_COMUNE_ACQUISTI")) {
      synchronized (PENDENTI) {
        PENDENTI
            .computeIfAbsent(player.getName(), k -> new ArrayList<>())
            .add(new Object[] {code, phrase, row});
      }
      return;
    }
    IndicazioniP6.registra(data, player, TIPO, code, phrase, row);
  }

  /** 23/12: writes the purchase rows kept by {@link #registra} on the real game. Never throws. */
  static void scriviPendenti(final GameState data, final GamePlayer player) {
    final List<Object[]> rows;
    synchronized (PENDENTI) {
      rows = PENDENTI.remove(player.getName());
    }
    if (rows == null) {
      return;
    }
    for (final Object[] r : rows) {
      try {
        IndicazioniP6.registra(data, player, TIPO, (String) r[0], (String) r[1], (JsonObject) r[2]);
      } catch (final RuntimeException e) {
        // the register never stops the game
      }
    }
  }
}
