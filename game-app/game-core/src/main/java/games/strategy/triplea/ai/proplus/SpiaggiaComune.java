package games.strategy.triplea.ai.proplus;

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
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * SPIAGGIA COMUNE (25/12, Matteo), switches {@code spiaggia_r5} and {@code spiaggia_r6}, off, in no
 * box, data {@value #RESOURCE}: the USA and the UK land in the same round. Before that round the
 * USA stay on board and gather, the UK buys more for the west and keeps its troops and transports
 * at home; from that round on the USA land where the beach holds, and the UK joins them ({@link
 * SbarcoComune}).
 */
public final class SpiaggiaComune {
  private SpiaggiaComune() {}

  public static final String RESOURCE = "proplus/strategia/spiaggia-comune.json";
  static final String TIPO = "spiaggia_comune";

  record Config(
      String usa,
      String regnoUnito,
      Map<String, Integer> round,
      int dalRound,
      int attesaDopo,
      double quota,
      int truppe,
      int trasporti,
      int passiMare,
      int unitaMinime,
      double sogliaRischio) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = SpiaggiaComune.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File della spiaggia comune non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final Map<String, Integer> rounds = new LinkedHashMap<>();
      v(o, "round")
          .getAsJsonObject()
          .entrySet()
          .forEach(e -> rounds.put(e.getKey(), e.getValue().getAsInt()));
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          v(o, "usa").getAsString(),
          v(o, "regno_unito").getAsString(),
          Map.copyOf(rounds),
          v(p, "dal_round").getAsInt(),
          v(p, "attesa_dopo").getAsInt(),
          v(p, "quota_preparazione").getAsDouble(),
          v(p, "truppe_obiettivo").getAsInt(),
          v(p, "trasporti_obiettivo").getAsInt(),
          v(p, "passi_mare").getAsInt(),
          v(p, "unita_minime_sbarco").getAsInt(),
          v(p, "soglia_rischio").getAsDouble());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      return o.getAsJsonObject(key).get("valore");
    }
  }

  /** The round of the landing for {@code player}'s alliance (0: the switches off). */
  static int appuntamento(@Nullable final GameState data, @Nullable final GamePlayer player) {
    int out = 0;
    if (data != null && player != null) {
      for (final StrategaInterruttori s :
          List.of(
              StrategaInterruttori.SPIAGGIA_R5,
              StrategaInterruttori.SPIAGGIA_R6,
              StrategaInterruttori.SBARCO_UK_R4,
              StrategaInterruttori.SBARCO_INSIEME_R5)) {
        if (TrasportiUsa.acceso(data, player, s)) {
          out = Math.max(out, Config.get().round().getOrDefault(s.id(), 0));
        }
      }
    }
    return out;
  }

  // ======================================================================== pure rules

  /** The USA wait on board (pure). */
  static boolean aspetta(final int round, final int appuntamento) {
    return round < appuntamento;
  }

  /** The UK prepares (pure): from the first round until the ally lands or the date is over. */
  static boolean prepara(
      final int round, final int appuntamento, final boolean landed, final Config c) {
    return appuntamento > 0
        && !landed
        && round >= c.dalRound()
        && round <= appuntamento + c.attesaDopo();
  }

  /** The UK's share for the west in % (pure). */
  static double quota(final double base, final int troops, final int transports, final Config c) {
    return troops >= c.truppe() && transports >= c.trasporti() ? base : Math.max(base, c.quota());
  }

  // ======================================================================== the two nations

  /** The USA stay on board this turn. */
  static boolean aspettaUsa(final GameState data, final GamePlayer player) {
    return player.getName().equals(Config.get().usa())
        && (aspetta(data.getSequence().getRound(), appuntamento(data, player))
            || SbarcoUk.aspettaUsa(data, player));
  }

  /** The UK is getting ready for the ally's landing. */
  static boolean preparaInglesi(final GameData data, final GamePlayer player) {
    return player.getName().equals(Config.get().regnoUnito()) && inPreparazione(data, player);
  }

  /** The alliance of {@code player} is getting ready for the landing. */
  static boolean inPreparazione(final GameData data, final GamePlayer player) {
    final Config c = Config.get();
    final int date = appuntamento(data, player);
    final int round = data.getSequence().getRound();
    // SBARCO UK: from the first round, with the planes and the ships kept at home
    if (!prepara(
        SbarcoUk.acceso(data, player) ? Math.max(round, c.dalRound()) : round, date, false, c)) {
      return false;
    }
    boolean landed = false;
    for (int r = date; r <= round; r++) {
      landed |=
          !IndicazioniP7.sbarchi(RegistroDecisioni.righe(data), c.usa(), r, c.unitaMinime())
              .isEmpty();
      // SBARCO UK: the UK's own landing too
      landed |=
          SbarcoUk.acceso(data, player)
              && !IndicazioniP7.sbarchi(
                      RegistroDecisioni.righe(data), c.regnoUnito(), r, c.unitaMinime())
                  .isEmpty();
    }
    return prepara(
        SbarcoUk.acceso(data, player) ? Math.max(round, c.dalRound()) : round, date, landed, c);
  }

  /** The transports near home, with their zone. */
  private static Map<Unit, Territory> trasporti(final GameState data, final GamePlayer player) {
    final Config c = Config.get();
    final Set<Territory> ports = ForzaStabile.porti(data, QuotaOvestUk.Config.get().casa());
    final Set<Territory> near = new LinkedHashSet<>(ports);
    near.addAll(
        SbarcoConcentrato.distanze(data, ports, c.passiMare(), SbarcoConcentrato.libera(player))
            .keySet());
    final Map<Unit, Territory> out = new LinkedHashMap<>();
    for (final Territory z : near) {
      z.getMatches(
              Matches.unitIsOwnedBy(player)
                  .and(Matches.unitIsSeaTransportButNotCombatSeaTransport()))
          .forEach(u -> out.put(u, z));
    }
    return out;
  }

  private static Set<Unit> truppe(final GameState data, final GamePlayer player) {
    final QuotaOvestUk.Config q = QuotaOvestUk.Config.get();
    final Set<Unit> out = new LinkedHashSet<>();
    for (final String name : q.casa()) {
      final Territory t = data.getMap().getTerritoryOrNull(name);
      if (t == null) {
        continue;
      }
      for (final Territory x : ReteSbarchi.distanzeTerra(data, t, q.distanzaCasa()).keySet()) {
        out.addAll(
            x.getMatches(
                Matches.unitIsOwnedBy(player)
                    .and(Matches.unitIsLand())
                    .and(Matches.unitIsNotInfrastructure())
                    .and(Matches.unitIsAaForAnything().negate())));
      }
    }
    return out;
  }

  /** The UK's share for the west this turn. */
  static double quotaInglese(final GameData data, final GamePlayer player, final double base) {
    if (!preparaInglesi(data, player)) {
      return base;
    }
    final Map<Unit, Territory> ships = trasporti(data, player);
    final int aboard = ships.keySet().stream().mapToInt(u -> u.getTransporting().size()).sum();
    final int home =
        Math.max(0, truppe(data, player).size() - QuotaOvestUk.Config.get().guarnigione());
    return quota(base, aboard + home, ships.size(), Config.get());
  }

  /**
   * The transports on their way home go on to the reachable zone nearest to a home port that is
   * safe enough. An empty one next to troops overseas stays free: the shuttle loads it there.
   */
  private static void versoCasa(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Map<Unit, Territory> ships) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<Territory> ports = ForzaStabile.porti(data, QuotaOvestUk.Config.get().casa());
    final Set<Unit> home = truppe(data, player);
    ships
        .entrySet()
        .removeIf(
            e ->
                !ports.contains(e.getValue())
                    && !e.getKey().isTransporting()
                    && data.getMap().getNeighbors(e.getValue(), Matches.territoryIsLand()).stream()
                        .flatMap(t -> t.getUnits().stream())
                        .anyMatch(
                            u ->
                                u.isOwnedBy(player)
                                    && ReteSbarchi.combattente(u)
                                    && !home.contains(u)));
    if (ships.isEmpty()) {
      return;
    }
    final Predicate<Territory> free = SbarcoConcentrato.libera(player);
    final Map<Territory, Integer> steps =
        SbarcoConcentrato.distanze(data, ports, Config.get().passiMare(), free);
    final Set<Territory> zones = new LinkedHashSet<>(steps.keySet());
    zones.addAll(ships.values());
    final Set<Territory> cleared = new LinkedHashSet<>(zones);
    cleared.removeIf(free.negate());
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    tm.populateEnemyAttackOptionsOfEveryEnemy(cleared, zones);
    final Set<GamePlayer> enemies = new LinkedHashSet<>();
    data.getPlayerList().getPlayers().stream().filter(player::isAtWar).forEach(enemies::add);
    final Map<Territory, Double> risk = new HashMap<>();
    final Map<Unit, Territory> now = new LinkedHashMap<>(ships);
    now.forEach(
        (tr, from) -> {
          final int moves = tr.getMovementLeft().intValue();
          final Map<Territory, Integer> reach =
              SbarcoConcentrato.distanze(data, List.of(from), moves, free);
          final Optional<Territory> to =
              reach.keySet().stream()
                  .filter(z -> free.test(z) && steps.containsKey(z))
                  .sorted(
                      Comparator.<Territory>comparingInt(steps::get)
                          .thenComparingInt(reach::get)
                          .thenComparing(Territory::getName))
                  .filter(
                      z ->
                          risk.computeIfAbsent(z, x -> rischio(proData, calc, tm, enemies, x))
                              <= Config.get().sogliaRischio())
                  .findFirst();
          final Optional<Territory> least =
              to.isPresent() || !SbarcoUk.acceso(data, player)
                  ? to
                  // SBARCO UK: no safe zone, the least exposed one, far from home if all alike
                  : reach.keySet().stream()
                      .filter(z -> free.test(z) && steps.containsKey(z))
                      .min(
                          Comparator.<Territory>comparingDouble(z -> risk.getOrDefault(z, 100.0))
                              .thenComparingInt(z -> -steps.get(z))
                              .thenComparing(Territory::getName));
          if (least.isEmpty()) {
            // no safe zone: the other rules and Hard decide
            ships.remove(tr);
          } else if (!least.get().equals(from)) {
            SbarcoConcentrato.muovi(data, player, del, List.of(tr), least.get());
            ships.put(tr, least.get());
          }
        });
  }

  private static double rischio(
      final ProData proData,
      final ProOddsCalculator calc,
      final ProTerritoryManager tm,
      final Set<GamePlayer> enemies,
      final Territory z) {
    return ForzaSbarco.vittoria(
        proData,
        calc,
        z,
        ForzaSbarco.minaccia(tm, z, enemies),
        List.copyOf(
            z.getMatches(
                Matches.isUnitAllied(proData.getPlayer())
                    .and(Matches.unitIsSea().or(Matches.unitIsAir())))));
  }

  /** The transports near home, loaded or not. */
  static int vicini(final GameState data, final GamePlayer player) {
    return trasporti(data, player).size();
  }

  /** The empty transports near home or on their way (0 when the UK does not prepare). */
  static int inArrivo(final GameData data, final GamePlayer player) {
    return preparaInglesi(data, player)
        ? (int) trasporti(data, player).keySet().stream().filter(u -> !u.isTransporting()).count()
        : 0;
  }

  /**
   * The units the UK keeps at home: the troops with every transport near in the combat move; in the
   * non-combat move the transports come home first, by safe zones ({@link #versoCasa}). Empty when
   * the UK does not prepare. Never throws.
   */
  static Set<Unit> tenute(
      final ProData proData,
      final ProOddsCalculator calc,
      final SbarcoConcentrato.Stato st,
      final @Nullable IMoveDelegate del) {
    final boolean nonCombat = del != null;
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      if (!preparaInglesi(data, player)) {
        return Set.of();
      }
      st.inizio(data.getSequence().getRound());
      final Set<Unit> out = new LinkedHashSet<>(truppe(data, player));
      final int home = out.size();
      final Map<Unit, Territory> ships = trasporti(data, player);
      if (nonCombat) {
        // SBARCO UK: all together in one port with the warships, if it holds (switch off: nothing)
        // TRASPORTI AL SICURO: the ships built overseas load before they leave (switch off:
        // nothing)
        final Set<Unit> loaded = CoperturaUk.caricaLontani(proData, calc, del);
        final Set<Unit> together = new LinkedHashSet<>(CoperturaUk.raduna(proData, calc, del));
        out.addAll(loaded);
        // TRASPORTI AL SICURO: those built overseas load and start (switch off: nothing)
        together.addAll(CoperturaUk.viaggio(proData, calc, del, together));
        out.addAll(together);
        final Map<Unit, Territory> others = new LinkedHashMap<>(ships);
        others.keySet().removeAll(together);
        versoCasa(proData, calc, del, others);
        ships.keySet().removeIf(u -> !together.contains(u) && !others.containsKey(u));
      } else {
        out.addAll(CoperturaUk.tenute(data, player));
      }
      int kept = 0;
      int aboard = 0;
      for (final Unit tr : ships.keySet()) {
        if (tr.getUnloaded().isEmpty()) {
          out.add(tr);
          out.addAll(tr.getTransporting());
          kept++;
          aboard += tr.getTransporting().size();
        }
      }
      out.forEach(u -> st.comuni.add(u.getId().toString()));
      if (!nonCombat) {
        final JsonObject row = new JsonObject();
        row.addProperty("round_appuntamento", appuntamento(data, player));
        row.addProperty("truppe_a_casa", home);
        row.addProperty("truppe_a_bordo", aboard);
        row.addProperty("trasporti", kept);
        IndicazioniP6.registra(
            data,
            player,
            TIPO,
            "SPIAGGIA_COMUNE_PREPARA",
            "truppe e trasporti fermi a casa per lo sbarco insieme agli USA",
            row);
      }
      return out;
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] SPIAGGIA COMUNE: " + e);
      return Set.of();
    }
  }
}
