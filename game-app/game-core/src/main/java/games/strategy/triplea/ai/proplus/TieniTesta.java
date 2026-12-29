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
import games.strategy.triplea.ai.pro.data.ProTerritory;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.OriginalOwnerTracker;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntToDoubleFunction;
import javax.annotation.Nullable;

/**
 * TIENI TESTA (24/12, Matteo), switch {@code tieni_testa}, off, in no box, data {@value #RESOURCE}:
 * a bridgehead taken is held and fed. Measured before (run 51553683079): half of the bridgeheads
 * lost were defended by 1-3 units, and the USA never reinforced one they already had.
 *
 * <ol>
 *   <li><b>Garrison</b>: the smallest group of own land units that keeps the enemy's retake at most
 *       {@code soglia_tenuta} stays; only the units above it advance.
 *   <li><b>Feed</b>: where the units ashore are not enough, the fewest transports in reach that
 *       make it hold unload there before any new landing.
 *   <li><b>United</b>: where not even that holds, the troops stay together (with every transport in
 *       reach) as long as taking the place costs the enemy at least {@code costo_minimo_pct} of
 *       what it destroys; the estimate counts every enemy unit in reach, which rarely all come.
 *   <li>Where the price is lower the troops are free to attack or leave.
 * </ol>
 */
public final class TieniTesta {
  private TieniTesta() {}

  public static final String RESOURCE = "proplus/strategia/tieni-testa.json";
  static final String TIPO = "tieni_testa";

  record Config(
      List<String> nazioni,
      double sogliaTenuta,
      double margineConferma,
      double sogliaRischio,
      double costoMinimo,
      int passiObiettivo,
      double valoreMinimo,
      int massimo) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = TieniTesta.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File di tieni_testa non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final List<String> nations = new ArrayList<>();
      v(o, "nazioni").getAsJsonArray().forEach(e -> nations.add(e.getAsString()));
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          List.copyOf(nations),
          v(p, "soglia_tenuta").getAsDouble(),
          v(p, "margine_conferma").getAsDouble(),
          v(p, "soglia_rischio").getAsDouble(),
          v(p, "costo_minimo_pct").getAsDouble(),
          v(p, "passi_obiettivo").getAsInt(),
          v(p, "valore_minimo").getAsDouble(),
          v(p, "teste_massime").getAsInt());
    }

    private static JsonElement v(final JsonObject o, final String key) {
      return o.getAsJsonObject(key).get("valore");
    }
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && Config.get().nazioni().contains(player.getName())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.TIENI_TESTA);
  }

  // ======================================================================== pure rule

  /**
   * The smallest {@code k} in 0..n with {@code retake(k) <= soglia} (pure; the retake falls with
   * the units), -1 when not even all of them are enough.
   */
  static int minimo(final int n, final IntToDoubleFunction retake, final double soglia) {
    if (retake.applyAsDouble(n) > soglia) {
      return -1;
    }
    int low = 0;
    int high = n;
    while (low < high) {
      final int mid = (low + high) / 2;
      if (retake.applyAsDouble(mid) <= soglia) {
        high = mid;
      } else {
        low = mid + 1;
      }
    }
    return low;
  }

  // ======================================================================== plan

  /** The turn's plan: who stays and which trips feed which bridgehead. */
  record Piano(
      Set<Unit> guarnigione,
      Map<Territory, List<PonteRegnoUnito.Viaggio>> viaggi,
      JsonArray teste) {

    Set<Unit> unita() {
      final Set<Unit> out = new LinkedHashSet<>(guarnigione);
      for (final List<PonteRegnoUnito.Viaggio> l : viaggi.values()) {
        for (final PonteRegnoUnito.Viaggio v : l) {
          out.add(v.trasporto);
          out.addAll(v.carico);
        }
      }
      return out;
    }
  }

  /** The bridgeheads with own or allied landed troops, with the value of the targets near them. */
  static Map<Territory, Double> teste(final ProData proData, final Config c) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Map<Territory, Double> value = new LinkedHashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      if (t.isWater()
          || t.getOwner().isNull()
          || ProUtils.isNeutralLand(t)
          || !(t.isOwnedBy(player) || player.isAllied(t.getOwner()))
          || data.getMap().getNeighbors(t, Matches.territoryIsWater()).isEmpty()
          || OriginalOwnerTracker.getOriginalOwner(t)
              .map(p -> c.nazioni().contains(p.getName()))
              .orElse(false)
          || !t.anyUnitsMatch(
              u -> Matches.unitIsLand().test(u) && c.nazioni().contains(u.getOwner().getName()))) {
        continue;
      }
      double v = 0;
      for (final var e : RinforzoATerra.vicini(data, t, c.passiObiettivo()).entrySet()) {
        if (SbarcoConcentrato.bersaglioValido(player, e.getKey())) {
          v +=
              RinforzoATerra.peso(
                  SbarcoConcentrato.valore(proData, player, e.getKey()), e.getValue());
        }
      }
      if (v >= c.valoreMinimo()) {
        value.put(t, v);
      }
    }
    return value;
  }

  /**
   * The plan on the board now. {@code busy}: units (ids) other steps use; {@code confermate}: ids
   * kept in the combat move, their bridgeheads get the confirmation margin.
   */
  static Piano piano(
      final ProData proData,
      final ProOddsCalculator calc,
      final Set<String> busy,
      final Set<String> confermate) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Config c = Config.get();
    final Set<Unit> garrison = new LinkedHashSet<>();
    final Map<Territory, List<PonteRegnoUnito.Viaggio>> feed = new LinkedHashMap<>();
    final JsonArray rows = new JsonArray();
    final Set<GamePlayer> axis = new LinkedHashSet<>();
    for (final GamePlayer p : data.getPlayerList().getPlayers()) {
      if (player.isAtWar(p)) {
        axis.add(p);
      }
    }
    final Map<Territory, Double> value = teste(proData, c);
    final List<Territory> order = new ArrayList<>(value.keySet());
    order.sort(
        Comparator.<Territory>comparingDouble(value::get)
            .reversed()
            .thenComparing(Territory::getName));
    final Set<Unit> used = new LinkedHashSet<>();
    final Set<Unit> promised = new LinkedHashSet<>();
    for (final Territory t : order.subList(0, Math.min(c.massimo(), order.size()))) {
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
      att.sort(Comparator.comparing(u -> u.getId().toString()));
      final List<Unit> others = new ArrayList<>();
      final List<Unit> mine = new ArrayList<>();
      for (final Unit u : t.getUnits()) {
        if (!player.isAllied(u.getOwner()) && !u.isOwnedBy(player)
            || Matches.unitIsInfrastructure().test(u)) {
          continue;
        }
        if (u.isOwnedBy(player)) {
          // the own planes are not a garrison: they land elsewhere
          if (Matches.unitIsLand().test(u)) {
            mine.add(u);
          }
        } else if (Matches.unitIsLand().test(u)) {
          others.add(u);
        }
      }
      // the cheap defenders stay, the armour is free first
      mine.sort(
          Comparator.comparingInt((Unit u) -> proData.getUnitValueMap().getInt(u.getType()))
              .thenComparing(u -> u.getId().toString()));
      final double limit =
          c.sogliaTenuta()
              + (mine.stream().anyMatch(u -> confermate.contains(u.getId().toString()))
                  ? c.margineConferma()
                  : 0);
      final JsonObject o = new JsonObject();
      o.addProperty("territorio", t.getName());
      o.addProperty("valore", AlleatiR5.round1(value.get(t)));
      o.addProperty("unita_asse_in_portata", att.size());
      o.addProperty("unita_proprie", mine.size());
      o.addProperty("unita_alleate", others.size());
      rows.add(o);
      final int k =
          minimo(
              mine.size(),
              n -> ripresa(proData, calc, t, att, bombard, others, mine.subList(0, n)),
              limit);
      if (k >= 0) {
        garrison.addAll(mine.subList(0, k));
        o.addProperty("stato", k == 0 ? "sicura" : "tenuta");
        o.addProperty("guarnigione", k);
        continue;
      }
      o.addProperty(
          "ripresa_asse_prima",
          AlleatiR5.round1(ripresa(proData, calc, t, att, bombard, others, mine)));
      final List<PonteRegnoUnito.Viaggio> all =
          PonteConcentrato.piano(proData, calc, t, o, Map.of(), c.sogliaRischio());
      final List<PonteRegnoUnito.Viaggio> go = new ArrayList<>();
      if (all != null) {
        for (final PonteRegnoUnito.Viaggio v : all) {
          final boolean taken =
              used.contains(v.trasporto)
                  || busy.contains(v.trasporto.getId().toString())
                  || v.carico.stream()
                      .anyMatch(
                          u ->
                              used.contains(u)
                                  || garrison.contains(u)
                                  || busy.contains(u.getId().toString()));
          if (!taken) {
            go.add(v);
          }
        }
      }
      final int n =
          go.isEmpty()
              ? -1
              : minimo(
                  go.size(),
                  i -> {
                    final List<Unit> def = new ArrayList<>(mine);
                    go.subList(0, i).forEach(v -> def.addAll(v.carico));
                    return ripresa(proData, calc, t, att, bombard, others, def);
                  },
                  limit);
      if (n < 0) {
        final List<Unit> def = new ArrayList<>(others);
        def.addAll(mine);
        go.forEach(v -> def.addAll(v.carico));
        final double cost = costo(proData, calc, t, att, bombard, def);
        o.addProperty("costo_nemico_pct", AlleatiR5.round1(cost));
        // SCORTA SULLA MINACCIA: with the troops the ally can land right after (switch off: not
        // counted)
        boolean together = false;
        if (cost < c.costoMinimo() && ScortaMinaccia.attiva(data, player)) {
          final List<Unit> ally =
              ReteSbarchi.rinforzi(data, player, t).stream()
                  .filter(u -> !promised.contains(u) && !def.contains(u))
                  .toList();
          if (!ally.isEmpty()) {
            final List<Unit> joint = new ArrayList<>(def);
            joint.addAll(ally);
            final double back = ripresa(proData, calc, t, att, bombard, joint, List.of());
            o.addProperty("unita_alleate_in_arrivo", ally.size());
            o.addProperty("ripresa_con_alleati_pct", AlleatiR5.round1(back));
            together = back <= limit;
            if (together) {
              promised.addAll(ally);
              o.addProperty("regge_con_alleati", true);
            }
          }
        }
        if (cost < c.costoMinimo() && !together) {
          o.addProperty("stato", "non_regge");
          continue;
        }
      }
      // RINFORZA TESTE: no troops where the enemy pays too little (switch off: as before)
      final boolean cheap =
          n < 0
              && RinforzaTeste.attiva(data, player)
              && !o.has("regge_con_alleati")
              && o.get("costo_nemico_pct").getAsDouble() < RinforzaTeste.Config.get().costoMinimo();
      if (cheap) {
        o.addProperty("rinforzi_risparmiati", go.size());
      }
      final List<PonteRegnoUnito.Viaggio> chosen =
          cheap ? List.of() : List.copyOf(go.subList(0, n < 0 ? go.size() : n));
      int units = 0;
      for (final PonteRegnoUnito.Viaggio v : chosen) {
        used.add(v.trasporto);
        used.addAll(v.carico);
        units += v.carico.size();
      }
      garrison.addAll(mine);
      if (!chosen.isEmpty()) {
        feed.put(t, chosen);
      }
      o.addProperty("stato", n < 0 ? "unita" : "alimentata");
      o.addProperty("guarnigione", mine.size());
      o.addProperty("trasporti_rinforzo", chosen.size());
      o.addProperty("unita_rinforzo", units);
    }
    return new Piano(garrison, feed, rows);
  }

  /** What the enemy loses taking {@code t}, in % of the value of the defenders. */
  static double costo(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final List<Unit> att,
      final List<Unit> bombard,
      final List<Unit> def) {
    if (att.isEmpty() || def.isEmpty()) {
      return 0;
    }
    return costo(
        PonteRegnoUnito.tuv(proData, def),
        calc.calculateBattleResults(proData, t, att, def, bombard).getTuvSwing());
  }

  /** The price in % (pure): defenders' value and the attacker's TUV swing. */
  static double costo(final double value, final double swing) {
    return value <= 0 ? 0 : 100 * (value - swing) / value;
  }

  static double ripresa(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final List<Unit> att,
      final List<Unit> bombard,
      final Collection<Unit> others,
      final Collection<Unit> ours) {
    if (att.isEmpty()) {
      return 0;
    }
    final List<Unit> def = new ArrayList<>(others);
    def.addAll(ours);
    if (def.isEmpty()) {
      return 100;
    }
    return calc.calculateBattleResults(proData, t, att, def, bombard).getWinPercentage();
  }

  // ======================================================================== moves

  /**
   * The combat move, before the landings: the garrisons and the reinforcements stay out of the
   * landings and of Hard's attacks (ids kept in {@code st}). Empty with the switch off. Never
   * throws.
   */
  static Set<Unit> riserva(
      final ProData proData, final ProOddsCalculator calc, final SbarcoConcentrato.Stato st) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    if (!attiva(data, player)) {
      return Set.of();
    }
    try {
      st.inizio(data.getSequence().getRound());
      st.rete.tenuta.clear();
      final Piano p = piano(proData, calc, st.comuni, Set.of());
      final Set<Unit> units = p.unita();
      units.forEach(u -> st.rete.tenuta.add(u.getId().toString()));
      if (!p.teste().isEmpty()) {
        registra(data, player, "TIENI_TESTA_RISERVA", "guarnigioni e rinforzi decisi", p, 0);
      }
      return units;
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] TIENI TESTA, riserva: " + e);
      st.rete.tenuta.clear();
      return Set.of();
    }
  }

  /** The non-combat move: the reinforcements unload, the garrisons stay. Returns those units. */
  static Set<Unit> nonCombattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final SbarcoConcentrato.Stato st) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Set<String> kept = new LinkedHashSet<>(st.rete.tenuta);
    st.rete.tenuta.clear();
    final Set<Unit> done = new LinkedHashSet<>();
    try {
      final Set<String> busy = new LinkedHashSet<>(st.comuni);
      // PARTENZA DIFESA: the guards of the places left stay there (switch off: none)
      busy.addAll(st.rete.guardie);
      final Piano p = piano(proData, calc, busy, kept);
      done.addAll(p.guarnigione());
      int ashore = 0;
      for (final var e : p.viaggi().entrySet()) {
        for (final PonteRegnoUnito.Viaggio v : e.getValue()) {
          final int n = PonteRegnoUnito.esegui(del, v, e.getKey());
          if (n > 0) {
            ashore += n;
            done.add(v.trasporto);
            done.addAll(v.carico);
            st.aBordo.remove(v.trasporto.getId().toString());
          }
        }
      }
      if (!p.teste().isEmpty()) {
        registra(
            data,
            player,
            ashore > 0 ? "TIENI_TESTA_ALIMENTATA" : "TIENI_TESTA_GUARNIGIONE",
            ashore > 0
                ? "i convogli rinforzano la testa di ponte che da sola non regge"
                : "le guarnigioni restano nelle teste di ponte",
            p,
            ashore);
      }
      // RINFORZA TESTE: the troops with no new target too (switch off: nothing)
      done.addAll(RinforzaTeste.nonCombattimento(proData, calc, del, st, done));
    } finally {
      done.forEach(u -> st.rete.tenuta.add(u.getId().toString()));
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

  private static void registra(
      final GameData data,
      final GamePlayer player,
      final String code,
      final String why,
      final Piano p,
      final int ashore) {
    final JsonObject row = new JsonObject();
    row.add("teste", p.teste());
    row.addProperty("unita_in_guarnigione", p.guarnigione().size());
    row.addProperty("unita_scaricate", ashore);
    IndicazioniP6.registra(data, player, TIPO, code, why, row);
  }
}
