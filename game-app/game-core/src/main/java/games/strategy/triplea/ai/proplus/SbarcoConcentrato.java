package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.MoveDescription;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.data.ProTerritoryManager;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProNationalObjectiveUtils;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.pro.util.ProUtils;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import games.strategy.triplea.delegate.battle.ScrambleLogic;
import games.strategy.triplea.delegate.remote.IMoveDelegate;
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
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import javax.annotation.Nullable;

/**
 * Step P6, A ({@code sbarco_concentrato}): for the nation of the data, the whole game, its LOADED
 * transports (own cargo on board when the combat move starts) are moved by this lever, before Hard:
 *
 * <ol>
 *   <li>Valid targets: land held by an enemy at war (never an allied base, never a neutral).
 *   <li>If the cargo that can reach a valid target this turn wins together with at least {@code
 *       soglia_vittoria}, all of it lands there at once; among such targets Hard's values decide
 *       (production, factory, victory city, capital), not the easiest. Repeated for the transports
 *       left.
 *   <li>Else the force waits on board ({@link Decisione#ATTESA}) for at most {@code
 *       round_di_attesa} round: in the non-combat move it gathers in one sea zone from which a
 *       valid target is reachable next turn (the transports arriving join it), with the smallest
 *       escort that is enough (all the escort if none is enough). It never unloads on a friendly
 *       base.
 *   <li>After the wait it lands anyway ({@link Decisione#SBARCO_DOPO_ATTESA}) on the valid target
 *       with the best exchange: value x win + enemy TUV destroyed - own TUV lost - the expected
 *       loss of the transports exposed (with every escort that can reach their zone).
 *   <li>Exposed transports: the answer is the escort, never a dropped landing.
 *   <li>After landing the empty transports are Hard's again; the purchases are Hard's.
 * </ol>
 *
 * <p>Every decision goes to the register (type {@value #TIPO}).
 */
public final class SbarcoConcentrato {
  private SbarcoConcentrato() {}

  static final String TIPO = "sbarco_concentrato";

  /** The decision for a group of loaded transports this turn. */
  enum Decisione {
    SBARCO_IN_FORZA,
    ATTESA,
    SBARCO_DOPO_ATTESA,
    AVVICINAMENTO
  }

  // ======================================================================== activation

  static boolean attivo(final GameState data, @Nullable final GamePlayer player) {
    return IndicazioniP6.attivo(data, player, StrategaInterruttori.SBARCO_CONCENTRATO)
        // step RETE DI SBARCHI (15/12): the nations of the network, also outside p6.json
        || ReteSbarchi.attiva(data, player);
  }

  // ======================================================================== pure rules

  /**
   * A valid target: land held by an enemy at war that belongs to the other main alliance (the
   * configurable alliances of the map); never a neutral (its own alliance, even if at war), never
   * allied or own.
   */
  static boolean bersaglioValido(final GamePlayer player, final Territory t) {
    if (t.isWater()
        || t.getOwner().isNull()
        || t.isOwnedBy(player)
        || !player.isAtWar(t.getOwner())
        || ProUtils.isNeutralLand(t)) {
      return false;
    }
    final Optional<String> own = ProPlusSettings.allianceOf(t.getData(), player);
    final Optional<String> theirs = ProPlusSettings.allianceOf(t.getData(), t.getOwner());
    return own.isPresent() && theirs.isPresent() && !own.equals(theirs);
  }

  /** One target's estimate with the cargo that can reach it. */
  record Stima(
      String bersaglio,
      List<String> trasporti,
      int unita,
      double vittoria,
      double valore,
      double tuvSwing,
      double rischio) {

    double scambio() {
      return calcola(vittoria, valore, tuvSwing, rischio);
    }

    static double calcola(
        final double vittoria, final double valore, final double tuvSwing, final double rischio) {
      return vittoria / 100.0 * valore + tuvSwing - rischio;
    }
  }

  /**
   * The landing in force (pure rule): among the estimates that win at least {@code soglia}, the one
   * of highest value (ties: higher win, then the name). Empty if none wins enough.
   */
  static Optional<Stima> inForza(final Collection<Stima> stime, final double soglia) {
    return stime.stream()
        .filter(s -> s.unita() > 0 && s.vittoria() >= soglia)
        .max(
            Comparator.comparingDouble(Stima::valore)
                .thenComparingDouble(Stima::vittoria)
                .thenComparing(Stima::bersaglio, Comparator.reverseOrder()));
  }

  /**
   * The landing after the wait (pure rule): the best exchange, whatever the win and the exposure
   * (ties: higher value, then the name). Empty only without estimates.
   */
  /**
   * Step PRESSIONE A OVEST (rete_pesata): the landing after the wait by exchange + weighted network
   * value (ties: higher value, then the name). Empty only without estimates.
   */
  static Optional<Stima> dopoAttesaPesata(
      final Collection<Stima> stime, final ToDoubleFunction<Stima> rete) {
    return stime.stream()
        .filter(s -> s.unita() > 0)
        .max(
            Comparator.comparingDouble((Stima s) -> s.scambio() + rete.applyAsDouble(s))
                .thenComparingDouble(Stima::valore)
                .thenComparing(Stima::bersaglio, Comparator.reverseOrder()));
  }

  /** The weighted network value of an estimate's target (its own weight for an important one). */
  private static double pesoRete(final ProData proData, final Stima s) {
    final Territory t = proData.getData().getMap().getTerritoryOrNull(s.bersaglio());
    if (t == null) {
      return 0;
    }
    return ReteSbarchi.importante(t)
        ? s.valore() * (ReteSbarchi.pesoProprio(proData, t) - 1)
        : ReteSbarchi.valoreRete(proData, t);
  }

  static Optional<Stima> dopoAttesa(final Collection<Stima> stime) {
    return stime.stream()
        .filter(s -> s.unita() > 0)
        .max(
            Comparator.comparingDouble(Stima::scambio)
                .thenComparingDouble(Stima::valore)
                .thenComparing(Stima::bersaglio, Comparator.reverseOrder()));
  }

  /**
   * The decision for one loaded transport without a landing in force (pure rule): out of reach of
   * every valid target = approach; in reach and waited at least {@code attesa} rounds = land
   * anyway; else wait.
   */
  static Decisione decisione(
      final boolean inPortata,
      @Nullable final Integer attesoDal,
      final int round,
      final int attesa) {
    if (!inPortata) {
      return Decisione.AVVICINAMENTO;
    }
    return attesoDal != null && round - attesoDal >= attesa
        ? Decisione.SBARCO_DOPO_ATTESA
        : Decisione.ATTESA;
  }

  /**
   * Hard's value of a target: 3 x production (national objectives included) x (1 + enemy factory) +
   * 3 x victory cities x their value + 3 x production x the capital's multiplier.
   */
  static double valore(final ProData proData, final GamePlayer player, final Territory t) {
    final IndicazioniP6.Config cfg = IndicazioniP6.Config.get();
    final double prod =
        TerritoryAttachment.getProduction(t) + ProNationalObjectiveUtils.value(proData, player, t);
    final int factory = ProMatches.territoryHasInfraFactoryAndIsEnemyLand(player).test(t) ? 1 : 0;
    final Optional<TerritoryAttachment> ta = TerritoryAttachment.get(t);
    final int vc = ta.map(TerritoryAttachment::getVictoryCity).orElse(0);
    final int capital = ta.map(TerritoryAttachment::isCapital).orElse(false) ? 1 : 0;
    return 3.0 * prod * (1 + factory)
        + 3.0 * vc * cfg.valoreCittaVittoria()
        + 3.0 * prod * cfg.moltiplicatoreCapitale() * capital;
  }

  // ===================================================================== turn's state

  /** A landing made this turn (or last turn, for the follow-up). */
  static final class Sbarco {
    final String decisione;
    final String bersaglio;
    final List<String> trasporti;
    final Map<String, String> zone;
    final int unita;
    final int round;
    final JsonObject riga;
    int sbarcate;

    Sbarco(
        final String decisione,
        final String bersaglio,
        final List<String> trasporti,
        final Map<String, String> zone,
        final int unita,
        final int round,
        final JsonObject riga) {
      this.decisione = decisione;
      this.bersaglio = bersaglio;
      this.trasporti = trasporti;
      this.zone = zone;
      this.unita = unita;
      this.round = round;
      this.riga = riga;
    }
  }

  /** The state of one AI (one nation) across its turns. */
  public static final class Stato {
    /** Transport id → the round it first waited in reach of a valid target. */
    final Map<String, Integer> attese = new TreeMap<>();

    /** The landings of the current round (from the combat move). */
    final List<Sbarco> sbarchi = new ArrayList<>();

    /** Last round's landings, for the follow-up at the start of the next turn. */
    final List<Sbarco> daSeguire = new ArrayList<>();

    /** The loaded transports left on board this round (ids). */
    final Set<String> aBordo = new LinkedHashSet<>();

    /** The troops waiting at a base this round (ids): held in the non-combat move too. */
    final Set<String> truppeBase = new LinkedHashSet<>();

    /** Step RETE DI SBARCHI: the measure of the network across the rounds. */
    final ReteSbarchi.Stato rete = new ReteSbarchi.Stato();

    /** Step ORCHESTRATORE OVEST: the phase of the western front across the rounds. */
    final FronteOvest.Stato ovest = new FronteOvest.Stato();

    /** FORZA STABILE: the last gathering zone and whether the first landing was written. */
    String ultimoRaduno = "-";

    int roundRaduno = -1;

    boolean primoSbarco;

    /** SBARCO COMUNE: the units kept for the ally's landing of the round (ids). */
    final Set<String> comuni = new LinkedHashSet<>();

    /** SBARCO COMUNE: the landing chosen in the combat move. */
    @Nullable String sbarcoComune;

    int round = -1;

    /** The memory saved in the game was read (or there was none): once per AI. */
    boolean letta;

    void inizio(final int r) {
      if (r != round) {
        round = r;
        sbarchi.clear();
        aBordo.clear();
        truppeBase.clear();
        comuni.clear();
        sbarcoComune = null;
      }
    }
  }

  // ===================================================================== combat move

  /**
   * The combat move before Hard's (real board): landings in force, landings after the wait, the
   * waits. Returns every loaded transport and its cargo (Hard must leave them in its combat move).
   */
  static Set<Unit> combattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Stato st) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final int round = data.getSequence().getRound();
    st.inizio(round);
    final IndicazioniP6.Config cfg = IndicazioniP6.Config.get();
    // step RETE DI SBARCHI: the network is measured every round (its stall unlocks the strike)
    final boolean rete = ReteSbarchi.attiva(data, player);
    if (rete) {
      ReteSbarchi.aggiorna(proData, st.rete);
    }
    final boolean catena = CatenaSbarchi.attiva(data, player);
    final List<Unit> loaded = caricati(data, player);
    // the force at the bases: empty transports next to a friendly base with own troops (planned
    // load)
    final Map<Unit, Carico> atBase = allaBase(data, player);
    // SBARCO COMUNE: the units kept for the ally's landing are not of this force
    if (!st.comuni.isEmpty() || !st.rete.tenuta.isEmpty() || !st.rete.guardie.isEmpty()) {
      final Predicate<Unit> kept =
          u ->
              st.comuni.contains(u.getId().toString())
                  || st.rete.tenuta.contains(u.getId().toString())
                  || st.rete.guardie.contains(u.getId().toString());
      loaded.removeIf(kept);
      atBase
          .entrySet()
          .removeIf(e -> kept.test(e.getKey()) || e.getValue().truppe().stream().anyMatch(kept));
    }
    final List<Unit> force = new ArrayList<>(loaded);
    force.addAll(atBase.keySet());
    final Forza f = new Forza(atBase);
    st.truppeBase.clear();
    if (force.isEmpty()) {
      st.attese.clear();
      return Set.of();
    }
    final Set<Unit> held = new LinkedHashSet<>();
    for (final Unit tr : loaded) {
      held.add(tr);
      held.addAll(tr.getTransporting());
    }
    // FORZA STABILE: with a convoy at sea the force is its escort, not Hard's attack
    final boolean stabile = ForzaStabile.attiva(data, player);
    if (stabile && !loaded.isEmpty()) {
      held.addAll(ForzaStabile.forza(data, player));
    }
    final Map<Unit, Territory> where = posizioni(data, force);
    // step RETE DI SBARCHI (15/12): the unload zone is the least threatened one in reach, and the
    // transports' exposure there is estimated for every landing of the network
    final Minacce threats =
        rete ? new Minacce(proData, calc, zoneRaggiungibili(data, player, force, where, f)) : null;
    final Map<Territory, Map<Unit, Arrivo>> reach =
        raggiunge(data, player, force, where, f, threats == null ? null : threats::tuv);
    final Rischio exposure =
        threats == null ? null : new Rischio(proData, calc, player, reach, threats);
    final Set<Unit> inReach = new LinkedHashSet<>();
    reach.values().forEach(m -> inReach.addAll(m.keySet()));
    // the waits of transports no longer loaded and of bases without a force in reach are over
    final Set<String> keys = new HashSet<>();
    loaded.forEach(u -> keys.add(f.chiave(u)));
    inReach.forEach(u -> keys.add(f.chiave(u)));
    st.attese.keySet().retainAll(keys);

    // the turn's context for every row
    final JsonObject ctx = new JsonObject();
    final List<Unit> cargo = new ArrayList<>();
    loaded.forEach(u -> cargo.addAll(u.getTransporting()));
    ctx.add("carico_a_bordo", TrasportiProtetti.perTipo(cargo));
    ctx.addProperty("unita_a_bordo", cargo.size());
    ctx.addProperty("trasporti_carichi", loaded.size());
    final List<Unit> baseTroops = new ArrayList<>();
    atBase.values().forEach(c -> baseTroops.addAll(c.truppe()));
    ctx.add("carico_alle_basi", TrasportiProtetti.perTipo(baseTroops));
    ctx.addProperty("unita_alle_basi", baseTroops.size());
    ctx.addProperty("trasporti_alle_basi", atBase.size());
    final JsonArray basesJson = new JsonArray();
    atBase.values().stream()
        .map(c -> c.base().getName())
        .distinct()
        .sorted()
        .forEach(basesJson::add);
    ctx.add("basi", basesJson);
    ctx.addProperty("trasporti_in_portata", inReach.size());
    if (inReach.isEmpty() && loaded.isEmpty()) {
      return held;
    }
    ctx.add("scorta_in_mare", TrasportiProtetti.perTipo(ForzaSbarco.flotta(data, player)));
    ctx.addProperty("soglia_vittoria", cfg.sogliaVittoria());
    if (catena) {
      ctx.addProperty("settore_catena", CatenaSbarchi.settore(data, player).orElse(""));
    }

    // SPIAGGIA COMUNE: before the round of the joint landing the force waits on board
    final boolean aspetta = SpiaggiaComune.aspettaUsa(data, player);
    if (aspetta) {
      IndicazioniP6.registra(
          data,
          player,
          SpiaggiaComune.TIPO,
          "SPIAGGIA_COMUNE_ATTESA",
          "si raccoglie la forza a bordo fino al round dello sbarco con gli inglesi",
          ctx.deepCopy());
    }
    // FRONTE RUSSO: the coasts of the first landing (switch off: empty, every target)
    final Set<String> east = FronteRusso.spiagge(data, player);
    final SbarcoInsieme insieme = new SbarcoInsieme(proData, calc, st);
    final Set<Unit> remaining = new LinkedHashSet<>(inReach);
    final JsonArray targets = new JsonArray();
    boolean first = true;
    // 1. landings in force (repeated for the transports left)
    while (!aspetta && !remaining.isEmpty()) {
      final List<Stima> est = new ArrayList<>();
      for (final var e : ordinati(reach)) {
        final List<Unit> group = gruppo(e.getValue(), remaining);
        if (!group.isEmpty()) {
          est.add(stima(proData, calc, player, e.getKey(), group, null, f));
        }
      }
      if (first) {
        est.forEach(s -> targets.add(json(s)));
        ctx.add("bersagli", targets);
      }
      if (!east.isEmpty() && st.sbarchi.isEmpty()) {
        est.removeIf(s -> !east.contains(s.bersaglio()));
      }
      // SBARCO INSIEME: only where the beach holds with the ally that follows (off: nothing)
      insieme.filtra(est, s -> carico(gruppo(reach.get(s), remaining), f));
      // step CATENA DI SBARCHI: only the sector's targets
      if (catena) {
        est.removeIf(s -> !CatenaSbarchi.nelSettore(data, player, s.bersaglio()));
      }
      final Optional<ReteSbarchi.Scelta> netChoice =
          rete
              ? ReteSbarchi.scegli(
                  proData,
                  calc,
                  est,
                  s ->
                      carico(
                          gruppo(
                              reach.get(data.getMap().getTerritoryOrNull(s.bersaglio())),
                              remaining),
                          f),
                  s -> {
                    final Territory tt = data.getMap().getTerritoryOrNull(s.bersaglio());
                    return exposure.nemica(tt, gruppo(reach.get(tt), remaining));
                  },
                  st.rete,
                  cfg.sogliaVittoria(),
                  ctx)
              : Optional.empty();
      final Optional<Stima> best =
          rete ? netChoice.map(ReteSbarchi.Scelta::stima) : inForza(est, cfg.sogliaVittoria());
      if (best.isEmpty()) {
        // step CATENA DI SBARCHI: the force reaches the sector and lands nothing = failed attempt
        if (catena && first && !est.isEmpty()) {
          CatenaSbarchi.vuoto(data, player, ctx);
        }
        break;
      }
      first = false;
      final Territory t = data.getMap().getTerritoryOrNull(best.get().bersaglio());
      final List<Unit> group = gruppo(reach.get(t), remaining);
      final int before = st.sbarchi.size();
      // FORZA STABILE: the zones are read before the landing (the escort it needs is then taken)
      // and the escort sails with it where enemy planes scramble against the landing
      final Map<Unit, Territory> need =
          stabile && exposure != null ? exposure.impegno(t, group) : Map.of();
      if (!need.isEmpty()) {
        held.addAll(exposure.salpa(del, need));
      }
      final JsonObject landCtx = ctx.deepCopy();
      netChoice.ifPresent(
          c -> {
            landCtx.addProperty("esito_rete", c.esito().name());
            if (c.riga().has("candidati_rete")) {
              for (final var x : c.riga().getAsJsonArray("candidati_rete")) {
                final JsonObject o = x.getAsJsonObject();
                if (t.getName().equals(o.get("territorio").getAsString())) {
                  landCtx.add("trasporti_esposti_pct", o.get("trasporti_esposti_pct"));
                }
              }
            }
          });
      sbarca(
          data,
          player,
          del,
          st,
          Decisione.SBARCO_IN_FORZA,
          best.get(),
          t,
          group,
          reach.get(t),
          f,
          landCtx,
          String.format(
                  java.util.Locale.ROOT,
                  "tutto il carico che arriva vince %.1f%% (>= %.0f%%): il bersaglio valido di valore"
                      + " piu' alto (%.1f)",
                  best.get().vittoria(),
                  cfg.sogliaVittoria(),
                  best.get().valore())
              + netChoice.map(c -> " - rete: " + c.esito().name()).orElse(""));
      remaining.removeAll(group);
      if (st.sbarchi.size() > before && exposure != null) {
        exposure.sbarcato = true;
      }
      if (st.sbarchi.size() > before && !need.isEmpty()) {
        exposure.prenota(need);
      }
      if (netChoice.isPresent() && st.sbarchi.size() > before) {
        held.addAll(convergi(data, player, del, t, netChoice.get().confinanti()));
        // step CATENA (catena 2): the allied reinforcements counted in the hold are booked
        if (catena) {
          CatenaSbarchi.prenota(data, player, t, netChoice.get().rinforzi());
        }
      }
    }
    if (first) {
      ctx.add("bersagli", targets);
    }
    // 2. landings after the wait: the best exchange, exposure included
    final Set<Unit> forced = new LinkedHashSet<>();
    for (final Unit tr : remaining) {
      if (!aspetta
          && decisione(true, st.attese.get(f.chiave(tr)), round, cfg.roundDiAttesa())
              == Decisione.SBARCO_DOPO_ATTESA) {
        forced.add(tr);
      }
    }
    // step ORCHESTRATORE OVEST: in the pressure phase the loaded fleet is the threat, no landing
    // after the wait (unless the pressure does not work)
    if (FronteOvest.attivo(data, player) && !FronteOvest.sbarchiDopoAttesa(data, st.ovest)) {
      st.ovest.trattenuti = forced.size();
      forced.clear();
    }
    if (!forced.isEmpty()) {
      final Rischio risk =
          exposure != null
              ? exposure
              : new Rischio(
                  proData, calc, player, reach, new Minacce(proData, calc, zone(reach, remaining)));
      while (!forced.isEmpty()) {
        final List<Stima> est = new ArrayList<>();
        for (final var e : ordinati(reach)) {
          final List<Unit> group = gruppo(e.getValue(), remaining);
          if (group.stream().anyMatch(forced::contains)) {
            est.add(stima(proData, calc, player, e.getKey(), group, risk, f));
          }
        }
        if (!east.isEmpty() && st.sbarchi.isEmpty()) {
          est.removeIf(s -> !east.contains(s.bersaglio()));
        }
        insieme.filtra(est, s -> carico(gruppo(reach.get(s), remaining), f));
        if (catena) {
          est.removeIf(s -> !CatenaSbarchi.nelSettore(data, player, s.bersaglio()));
        }
        if (rete) {
          // step RETE DI SBARCHI: after the wait no unsafe important target and no losing exchange,
          // unless the force waited attesa_massima rounds (then the rule of sbarco_concentrato)
          final boolean longWait =
              forced.stream()
                  .map(u -> st.attese.get(f.chiave(u)))
                  .anyMatch(
                      since ->
                          since != null
                              && round - since >= ReteSbarchi.Config.get().attesaMassima());
          final boolean stalled =
              catena
                  ? CatenaSbarchi.stallo(data, player)
                  : st.rete.stallo(ReteSbarchi.Config.get().roundStallo());
          // FORZA STABILE: no landing the free escort does not cover, before the longest wait
          // nor one the Axis retakes at once
          if (stabile && !longWait) {
            est.removeIf(s -> st.rete.riprese.contains(s.bersaglio()));
          }
          // never where the planes that scramble beat the transports and the free escort
          if (stabile && exposure != null) {
            est.removeIf(
                s -> {
                  final Territory tt = data.getMap().getTerritoryOrNull(s.bersaglio());
                  return exposure.intercettato(tt, gruppo(reach.get(tt), remaining));
                });
          }
          if (stabile && !longWait && exposure != null) {
            est.removeIf(
                s -> {
                  final Territory tt = data.getMap().getTerritoryOrNull(s.bersaglio());
                  return exposure.nemica(tt, gruppo(reach.get(tt), remaining))
                      > ForzaStabile.Config.get().sogliaSbarco();
                });
          }
          if (!longWait) {
            est.removeIf(
                s ->
                    s.scambio() < 0
                        || (!stalled
                            && ReteSbarchi.importante(
                                data.getMap().getTerritoryOrNull(s.bersaglio()))));
          }
          // step PRESSIONE A OVEST (rete_pesata): also after the longest wait only important
          // targets or territories with weighted network value (no landing far from every key)
          // SBARCO PRESTO: the same before the longest wait (no detour far from every key)
          if (PressioneOvest.pesata(data, player)
              || (!longWait && SbarcoPresto.attiva(data, player))) {
            est.removeIf(
                s -> {
                  final Territory tt = data.getMap().getTerritoryOrNull(s.bersaglio());
                  return tt == null
                      || (!ReteSbarchi.importante(tt)
                          && ReteSbarchi.valoreRete(proData, tt)
                                  + FronteRusso.premio(data, player, tt)
                              <= 0);
                });
          }
          if (est.isEmpty()) {
            final JsonObject row = ctx.deepCopy();
            row.addProperty("trasporti", forced.size());
            ReteSbarchi.registra(
                data,
                player,
                "RETE_ATTESA",
                "dopo l'attesa nessun nodo di rete con scambio positivo: la forza resta a bordo",
                row);
            break;
          }
        }
        final Optional<Stima> best =
            rete && PressioneOvest.pesata(data, player)
                ? dopoAttesaPesata(est, s -> pesoRete(proData, s))
                : dopoAttesa(est);
        if (best.isEmpty()) {
          break;
        }
        final Territory t = data.getMap().getTerritoryOrNull(best.get().bersaglio());
        final List<Unit> group = gruppo(reach.get(t), remaining);
        if (best.get().scambio() < 0
            && group.stream().filter(forced::contains).allMatch(f::allaBase)) {
          // the troops still at a base are not thrown away: released to Hard, the wait is over
          final List<Unit> released = group.stream().filter(f::allaBase).toList();
          final JsonObject rel = ctx.deepCopy();
          rel.addProperty("bersaglio", t.getName());
          rel.addProperty("scambio", AlleatiR5.round1(best.get().scambio()));
          rel.addProperty("trasporti", released.size());
          rel.addProperty("unita", carico(released, f).size());
          rel.addProperty("rilasciate_a_hard", true);
          IndicazioniP6.registra(
              data,
              player,
              TIPO,
              Decisione.SBARCO_DOPO_ATTESA.name(),
              "dopo un round di attesa alla base lo scambio migliore e' negativo: le truppe restano"
                  + " alla base e tornano a Hard",
              rel);
          released.forEach(u -> st.attese.remove(f.chiave(u)));
          remaining.removeAll(released);
          forced.removeAll(released);
          continue;
        }
        final JsonObject c2 = ctx.deepCopy();
        final JsonArray alt = new JsonArray();
        est.forEach(s -> alt.add(json(s)));
        c2.add("bersagli_dopo_attesa", alt);
        if (stabile && exposure != null) {
          final Map<Unit, Territory> need = exposure.impegno(t, group);
          held.addAll(exposure.salpa(del, need));
          exposure.prenota(need);
        }
        sbarca(
            data,
            player,
            del,
            st,
            Decisione.SBARCO_DOPO_ATTESA,
            best.get(),
            t,
            group,
            reach.get(t),
            f,
            c2,
            String.format(
                java.util.Locale.ROOT,
                "dopo un round di attesa: lo scambio migliore (%.1f = %.1f%% x %.1f + TUV %.1f -"
                    + " rischio trasporti %.1f)",
                best.get().scambio(),
                best.get().vittoria(),
                best.get().valore(),
                best.get().tuvSwing(),
                best.get().rischio()));
        remaining.removeAll(group);
        forced.removeAll(group);
      }
    }
    if (stabile && exposure != null && !exposure.esaminate.isEmpty()) {
      final JsonObject row = new JsonObject();
      row.add("zone", exposure.esaminate);
      ForzaStabile.registra(
          data,
          player,
          "FORZA_STABILE_COPERTURA",
          "minaccia e scorta che arriva nelle zone di scarico esaminate",
          row);
    }
    // 3. the waits and the approaches
    for (final Unit tr : loaded) {
      final String id = tr.getId().toString();
      if (!tr.getUnloaded().isEmpty() || !tr.isTransporting()) {
        st.attese.remove(id);
      }
    }
    final List<Unit> waiting = new ArrayList<>();
    final List<Unit> approaching = new ArrayList<>();
    int beyond = 0;
    for (final Unit tr : atBase.keySet()) {
      if (remaining.contains(tr) && tr.getUnloaded().isEmpty()) {
        st.attese.putIfAbsent(f.chiave(tr), round);
        waiting.add(tr);
        // the troops wait at the base: out of Hard's combat and non-combat move this turn
        for (final Unit u : atBase.get(tr).truppe()) {
          held.add(u);
          st.truppeBase.add(u.getId().toString());
        }
      }
    }
    for (final Unit tr : loaded) {
      if (!tr.isTransporting()) {
        continue;
      }
      final String id = tr.getId().toString();
      final Integer since = st.attese.get(id);
      if (since != null && round - since >= cfg.roundDiAttesa()) {
        beyond++;
      }
      if (remaining.contains(tr)) {
        st.attese.putIfAbsent(id, round);
        waiting.add(tr);
      } else {
        approaching.add(tr);
      }
      st.aBordo.add(id);
    }
    if (!waiting.isEmpty()) {
      final JsonObject row = ctx.deepCopy();
      row.addProperty("trasporti", waiting.size());
      row.addProperty("unita", carico(waiting, f).size());
      row.addProperty("alle_basi", waiting.stream().filter(f::allaBase).count());
      row.addProperty("oltre_un_round", beyond);
      row.addProperty(
          "perche",
          "nessun bersaglio valido raggiungibile vince con tutto il carico: si resta a bordo e ci si"
              + " raduna (al massimo "
              + cfg.roundDiAttesa()
              + " round)");
      IndicazioniP6.registra(
          data, player, TIPO, Decisione.ATTESA.name(), row.get("perche").getAsString(), row);
    }
    if (!approaching.isEmpty()) {
      final JsonObject row = ctx.deepCopy();
      row.addProperty("trasporti", approaching.size());
      row.addProperty("unita", carico(approaching, f).size());
      row.addProperty("oltre_un_round", waiting.isEmpty() ? beyond : 0);
      row.addProperty(
          "perche",
          "nessun bersaglio valido raggiungibile in questo turno: ci si avvicina a bordo");
      IndicazioniP6.registra(
          data, player, TIPO, Decisione.AVVICINAMENTO.name(), row.get("perche").getAsString(), row);
    }
    return held;
  }

  /** Lands {@code group} on {@code t}; registers the decision; the landing for the outcome. */
  private static void sbarca(
      final GameData data,
      final GamePlayer player,
      final IMoveDelegate del,
      final Stato st,
      final Decisione d,
      final Stima s,
      final Territory t,
      final List<Unit> group,
      final Map<Unit, Arrivo> arrivals,
      final Forza f,
      final JsonObject ctx,
      final String why) {
    int landed = 0;
    final List<String> ids = new ArrayList<>();
    final Map<String, String> zones = new LinkedHashMap<>();
    final List<Unit> landedUnits = new ArrayList<>();
    for (final Unit tr : group) {
      final Arrivo a = arrivals.get(tr);
      final List<Unit> cargo = new ArrayList<>(f.carico(tr));
      if (a == null || cargo.isEmpty()) {
        continue;
      }
      if (f.allaBase(tr)) {
        // the load at the base, in the same combat move
        final Territory from = a.rotta().getStart();
        final Map<Unit, Unit> map = new HashMap<>();
        cargo.forEach(u -> map.put(u, tr));
        final Optional<String> err =
            del.performMove(new MoveDescription(cargo, new Route(f.base(tr), from), map));
        if (err.isPresent()) {
          ProLogger.warn("[Pro+] P6 sbarco: carico alla base non riuscito " + err.get());
          continue;
        }
      }
      if (a.rotta().numberOfSteps() > 0) {
        final List<Unit> units = new ArrayList<>(List.of(tr));
        units.addAll(cargo);
        final Optional<String> err = del.performMove(new MoveDescription(units, a.rotta()));
        if (err.isPresent()) {
          ProLogger.warn("[Pro+] P6 sbarco: rotta non riuscita " + err.get());
          continue;
        }
      }
      final Optional<String> err =
          del.performMove(new MoveDescription(cargo, new Route(a.zona(), t)));
      if (err.isPresent()) {
        ProLogger.warn("[Pro+] P6 sbarco: scarico non riuscito " + err.get());
        continue;
      }
      landed += cargo.size();
      landedUnits.addAll(cargo);
      ids.add(tr.getId().toString());
      zones.put(tr.getId().toString(), a.zona().getName());
      st.attese.remove(f.chiave(tr));
    }
    final JsonObject row = ctx.deepCopy();
    row.addProperty("bersaglio", t.getName());
    row.addProperty("perche", why);
    row.addProperty("vittoria_pct", AlleatiR5.round1(s.vittoria()));
    row.addProperty("valore", AlleatiR5.round1(s.valore()));
    row.addProperty("tuv_swing", AlleatiR5.round1(s.tuvSwing()));
    row.addProperty("rischio_trasporti", AlleatiR5.round1(s.rischio()));
    row.addProperty("scambio", AlleatiR5.round1(s.scambio()));
    row.addProperty("trasporti", ids.size());
    row.addProperty("unita_previste", s.unita());
    row.addProperty("unita_sbarcate", landed);
    row.add("sbarcate", TrasportiProtetti.perTipo(landedUnits));
    final JsonObject z = new JsonObject();
    zones.values().forEach(n -> z.addProperty(n, z.has(n) ? z.get(n).getAsInt() + 1 : 1));
    row.add("zone_di_scarico", z);
    IndicazioniP6.registra(data, player, TIPO, d.name(), why, row);
    if (landed > 0) {
      final Sbarco sb =
          new Sbarco(d.name(), t.getName(), List.copyOf(ids), zones, landed, st.round, row);
      sb.sbarcate = landed;
      st.sbarchi.add(sb);
      if (!st.primoSbarco && ForzaStabile.attiva(data, player)) {
        st.primoSbarco = true;
        final JsonObject first = new JsonObject();
        final Set<String> from = new LinkedHashSet<>();
        for (final Unit tr : group) {
          if (ids.contains(tr.getId().toString())) {
            from.add(arrivals.get(tr).rotta().getStart().getName());
          }
        }
        first.add("zone_di_partenza", ForzaStabile.nomi(from));
        first.addProperty("ultimo_raduno", st.ultimoRaduno);
        first.addProperty("bersaglio", t.getName());
        first.add("zone_di_scarico", z.deepCopy());
        first.addProperty("unita_sbarcate", landed);
        first.addProperty("perche", why);
        if (ctx.has("bersagli")) {
          first.add("alternative", ctx.get("bersagli").deepCopy());
        }
        ForzaStabile.registra(
            data, player, "FORZA_STABILE_PRIMO_SBARCO", "il primo sbarco della partita", first);
      }
      // step CATENA DI SBARCHI: an attempt in the sector (judged next round)
      if (CatenaSbarchi.attiva(data, player)) {
        CatenaSbarchi.sbarco(data, player, t.getName());
      }
    }
  }

  /**
   * Step RETE DI SBARCHI: the own troops next to {@code t} join the strike (the convergence by land
   * on the important target taken by sea). Returns the units moved.
   */
  private static List<Unit> convergi(
      final GameData data,
      final GamePlayer player,
      final IMoveDelegate del,
      final Territory t,
      final List<Unit> units) {
    final Map<Territory, List<Unit>> byFrom = new LinkedHashMap<>();
    final Map<Unit, Territory> where = posizioni(data, units);
    for (final Unit u : units) {
      final Territory from = where.get(u);
      if (from != null && !from.equals(t)) {
        byFrom.computeIfAbsent(from, k -> new ArrayList<>()).add(u);
      }
    }
    final List<Unit> moved = new ArrayList<>();
    for (final var e : byFrom.entrySet()) {
      final Optional<String> err =
          del.performMove(new MoveDescription(e.getValue(), new Route(e.getKey(), t)));
      if (err.isPresent()) {
        ProLogger.warn("[Pro+] rete: convergenza da " + e.getKey().getName() + " " + err.get());
      } else {
        moved.addAll(e.getValue());
      }
    }
    if (!moved.isEmpty()) {
      final JsonObject row = new JsonObject();
      row.addProperty("bersaglio", t.getName());
      row.add("unita", TrasportiProtetti.perTipo(moved));
      row.addProperty("territori", byFrom.size());
      ReteSbarchi.registra(
          data,
          player,
          "RETE_CONVERGENZA",
          "le truppe confinanti attaccano insieme allo sbarco",
          row);
    }
    return moved;
  }

  // ======================================================================== non combat

  /**
   * The non-combat move before Hard's: the outcome of the round's landings (with the smallest
   * escort that is enough for their transports), the gathering of the force left on board with its
   * escort. Returns the units Hard must leave where they are this turn.
   */
  static Set<Unit> nonCombattimento(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Stato st) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final IndicazioniP6.Config cfg = IndicazioniP6.Config.get();
    final Set<Unit> held = new LinkedHashSet<>();
    if (st.round != data.getSequence().getRound()) {
      return held;
    }
    final Map<String, Unit> byId = new HashMap<>();
    for (final Territory t : data.getMap().getTerritories()) {
      for (final Unit u : t.getMatches(Matches.unitIsOwnedBy(player))) {
        byId.put(u.getId().toString(), u);
      }
    }
    // SBARCO COMUNE: the ships and troops of the joint landing stay with it
    st.comuni.stream().map(byId::get).filter(java.util.Objects::nonNull).forEach(held::add);
    // TIENI TESTA: so do the garrisons and the reinforcements of the bridgeheads
    st.rete.tenuta.stream().map(byId::get).filter(java.util.Objects::nonNull).forEach(held::add);
    // PORTO SICURO: and the guards of the home port
    held.addAll(ForzaStabile.guardiaPorto(data, player));
    // DIFESA CASA USA: the troops the home needs against who is next to it (switch off: none)
    held.addAll(CasaUsa.ferme(data, player));
    // the troops waiting at a base stay there
    for (final String id : st.truppeBase) {
      final Unit u = byId.get(id);
      if (u != null) {
        held.add(u);
      }
    }
    // the outcomes and the escort of the landings' unload zones
    final Set<Territory> unloadZones = new LinkedHashSet<>();
    for (final Sbarco s : st.sbarchi) {
      s.zone.values().forEach(n -> unloadZones.add(data.getMap().getTerritoryOrNull(n)));
    }
    unloadZones.remove(null);
    // FORZA STABILE: a transport that retreated from the sea battle is escorted where it is
    final Map<String, String> dove = new HashMap<>();
    if (ForzaStabile.attiva(data, player)) {
      posizioni(data, ForzaSbarco.trasporti(data, player))
          .forEach((u, z) -> dove.put(u.getId().toString(), z.getName()));
      for (final Sbarco s : st.sbarchi) {
        s.zone.keySet().stream()
            .map(dove::get)
            .filter(java.util.Objects::nonNull)
            .forEach(n -> unloadZones.add(data.getMap().getTerritoryOrNull(n)));
      }
    }
    // the force left on board
    final List<Unit> onBoard = new ArrayList<>();
    for (final String id : st.aBordo) {
      final Unit tr = byId.get(id);
      if (tr != null && tr.isTransporting() && tr.getUnloaded().isEmpty()) {
        onBoard.add(tr);
      }
    }
    // step CATENA DI SBARCHI: the shuttle loads at home / at the bases and joins the gathering
    if (CatenaSbarchi.attiva(data, player)) {
      final Set<Unit> busy = new HashSet<>(held);
      onBoard.forEach(
          tr -> {
            busy.add(tr);
            busy.addAll(tr.getTransporting());
          });
      for (final Unit tr : CatenaSbarchi.spola(proData, calc, del, busy)) {
        if (!onBoard.contains(tr)) {
          onBoard.add(tr);
        }
      }
      busy.removeAll(onBoard);
      onBoard.forEach(tr -> busy.removeAll(tr.getTransporting()));
      held.addAll(busy);
      // step CATENA (catena 2): the loaded transports reinforce the held nodes that do not hold
      onBoard.removeAll(CatenaSbarchi.rinforzaNodi(proData, calc, del, onBoard, held));
    } else if (PressioneOvest.spola(data, player) || Spola.attiva(data, player)) {
      // step PRESSIONE A OVEST (minaccia_ovest): the same shuttle without the chain's sector; the
      // gathering below takes the loaded force toward the zones of highest value
      // step SPOLA: with the switch on, its own rule (nearest port that fills, safe stops) replaces
      // the chain's shuttle
      final Set<Unit> busy = new HashSet<>(held);
      onBoard.forEach(
          tr -> {
            busy.add(tr);
            busy.addAll(tr.getTransporting());
          });
      final List<Unit> loadedNow =
          Spola.attiva(data, player)
              ? Spola.esegui(proData, calc, del, busy, true)
              : CatenaSbarchi.spola(proData, calc, del, busy);
      for (final Unit tr : loadedNow) {
        if (!onBoard.contains(tr)) {
          onBoard.add(tr);
        }
      }
      busy.removeAll(onBoard);
      onBoard.forEach(tr -> busy.removeAll(tr.getTransporting()));
      held.addAll(busy);
      if (PressioneOvest.spola(data, player)) {
        PressioneOvest.registraSpola(data, player, loadedNow);
      }
    }
    // step RINFORZO A TERRA (22/12, Matteo): the force left on board unloads on an allied
    // bridgehead next to the targets instead of waiting at sea (not in the orchestrator's pressure)
    final List<Territory> home = CasaUsa.richiamo(data, player, onBoard);
    if (home.isEmpty()
        && RinforzoATerra.attiva(data, player)
        && !(FronteOvest.attivo(data, player) && FronteOvest.inPressione(data, st.ovest))) {
      onBoard.removeAll(RinforzoATerra.esegui(proData, calc, del, onBoard, held));
    }
    final Map<Unit, Territory> where = posizioni(data, onBoard);
    final boolean rete = ReteSbarchi.attiva(data, player);
    final Map<Territory, String> vicinoTeste = RinforzaTeste.raduno(proData, calc, onBoard);
    Optional<Raduno> gather = raduno(proData, player, onBoard, where, cfg, rete, vicinoTeste);
    // step ORCHESTRATORE OVEST: in the pressure phase the force waits at the base of highest value
    boolean atBase = false;
    if (FronteOvest.attivo(data, player) && FronteOvest.inPressione(data, st.ovest)) {
      final Optional<Raduno> b = FronteOvest.base(proData, onBoard, st.ovest);
      if (b.isPresent()) {
        gather = b;
        atBase = true;
      }
    }
    // DIFESA CASA USA: the convoy goes back to the home port and lands there
    if (!home.isEmpty()) {
      gather = Optional.of(new Raduno(home, Map.of()));
    }
    final Set<Territory> threatened = new LinkedHashSet<>(unloadZones);
    gather.ifPresent(
        r -> {
          threatened.addAll(r.candidate());
          threatened.addAll(r.vicine());
        });
    final ProTerritoryManager tm = new ProTerritoryManager(calc, proData);
    if (!threatened.isEmpty()) {
      tm.populateEnemyAttackOptionsOfEveryEnemy(threatened, threatened);
    }
    final Set<GamePlayer> enemies = nemici(data, player);
    for (final Sbarco s : st.sbarchi) {
      final Territory t = data.getMap().getTerritoryOrNull(s.bersaglio);
      final JsonObject row = new JsonObject();
      row.addProperty("decisione", s.decisione);
      row.addProperty("bersaglio", s.bersaglio);
      row.addProperty("unita_sbarcate", s.sbarcate);
      row.addProperty(
          "preso",
          t != null
              && !t.getOwner().isNull()
              && (t.isOwnedBy(player) || player.isAllied(t.getOwner())));
      row.addProperty("proprietario", t == null ? "?" : t.getOwner().getName());
      row.addProperty(
          "superstiti",
          t == null
              ? 0
              : t.getMatches(Matches.unitIsOwnedBy(player).and(Matches.unitIsLand())).size());
      final JsonArray zj = new JsonArray();
      final Map<String, List<Unit>> byZone = new TreeMap<>();
      for (final var e : s.zone.entrySet()) {
        final Unit tr = byId.get(e.getKey());
        if (tr != null) {
          byZone
              .computeIfAbsent(dove.getOrDefault(e.getKey(), e.getValue()), k -> new ArrayList<>())
              .add(tr);
        }
      }
      for (final var e : byZone.entrySet()) {
        final Territory z = data.getMap().getTerritoryOrNull(e.getKey());
        if (z == null) {
          continue;
        }
        // step RETE DI SBARCHI (15/12): with the network, if the smallest escort is not enough
        // every escort that reaches goes (as for the force on board)
        final JsonObject o =
            scorta(proData, calc, tm, enemies, del, z, e.getValue(), held, rete, cfg);
        zj.add(o);
      }
      row.add("zone", zj);
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          "ESITO_SBARCO",
          "esito dello sbarco dopo le battaglie; scorta minima ai trasporti nella zona di scarico",
          row);
    }
    // the gathering of the force on board
    if (gather.isPresent()) {
      final Raduno r = gather.get();
      final Territory z = scegliRaduno(proData, calc, tm, enemies, r, onBoard, held, cfg);
      st.ultimoRaduno = z.getName();
      st.roundRaduno = st.round;
      final JsonObject row = new JsonObject();
      row.addProperty("zona", z.getName());
      row.addProperty("bersaglio_vicino", r.bersaglio().getOrDefault(z, "-"));
      final String head = vicinoTeste.get(z);
      if (head != null) {
        row.addProperty("testa_a_un_turno", head);
      }
      if (!r.vicine().isEmpty() && !r.candidate().isEmpty()) {
        row.addProperty("sbarco_presto_tappa", r.vicine().contains(z));
        row.addProperty("zona_piu_utile", r.candidate().get(0).getName());
      }
      if (atBase) {
        st.ovest.base = z.getName();
        row.addProperty("base_pressione", true);
      }
      int arrived = 0;
      int transit = 0;
      final List<Unit> there = new ArrayList<>();
      // step SPOLA (21/12, Matteo): with spola on, the loaded convoys too stop only where the
      // realistic enemy attack wins at most soglia_rischio (the gathering zone has its escort
      // below)
      final boolean safe = Spola.attiva(data, player);
      final Map<Unit, Route> planned = new HashMap<>();
      Map<Territory, Double> risk = Map.of();
      int heldBack = 0;
      if (safe) {
        final Set<Territory> stops = new HashSet<>();
        for (final Unit tr : onBoard) {
          final Territory from = where.get(tr);
          if (from == null) {
            continue;
          }
          final List<Unit> units = new ArrayList<>(List.of(tr));
          units.addAll(tr.getTransporting());
          rottaVerso(data, player, from, z, units)
              .ifPresent(
                  rt -> {
                    planned.put(tr, rt);
                    rt.getAllTerritories().stream().filter(x -> !x.equals(z)).forEach(stops::add);
                  });
        }
        risk = Spola.rischi(proData, calc, stops);
      }
      for (final Unit tr : onBoard) {
        final Territory from = where.get(tr);
        held.add(tr);
        held.addAll(tr.getTransporting());
        if (from == null) {
          continue;
        }
        final List<Unit> units = new ArrayList<>(List.of(tr));
        units.addAll(tr.getTransporting());
        Optional<Route> route =
            safe ? Optional.ofNullable(planned.get(tr)) : rottaVerso(data, player, from, z, units);
        if (safe && route.isPresent() && route.get().numberOfSteps() > 0) {
          final List<Territory> all = route.get().getAllTerritories();
          final double[] rs = new double[all.size()];
          for (int i = 0; i < all.size(); i++) {
            rs[i] = all.get(i).equals(z) ? 0.0 : risk.getOrDefault(all.get(i), 0.0);
          }
          final int k = Spola.tappa(rs, Spola.Config.get().sogliaRischio());
          if (k < all.size() - 1) {
            heldBack++;
            route =
                k == 0
                    ? Optional.empty()
                    : Optional.of(new Route(all.get(0), all.subList(1, k + 1)));
          }
        }
        if (route.isEmpty() || route.get().numberOfSteps() == 0) {
          if (from.equals(z)) {
            arrived++;
            there.add(tr);
          } else {
            transit++;
          }
          continue;
        }
        if (del.performMove(new MoveDescription(units, route.get())).isPresent()) {
          transit++;
          continue;
        }
        if (route.get().getEnd().equals(z)) {
          arrived++;
          there.add(tr);
        } else {
          transit++;
        }
      }
      row.addProperty("trasporti_arrivati", arrived);
      row.addProperty("trasporti_in_viaggio", transit);
      if (!home.isEmpty()) {
        row.addProperty("richiamo_casa", true);
        row.addProperty("unita_sbarcate_a_casa", CasaUsa.sbarca(data, player, del, there, z));
      }
      if (safe) {
        row.addProperty("fermati_per_rischio", heldBack);
      }
      row.addProperty("unita_a_bordo", carico(onBoard).size());
      if (!there.isEmpty()) {
        row.add("scorta", scorta(proData, calc, tm, enemies, del, z, there, held, true, cfg));
      }
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          "RADUNO",
          "la forza resta a bordo e si raduna in una zona da cui un bersaglio valido e'"
              + " raggiungibile il turno dopo",
          row);
    } else {
      for (final Unit tr : onBoard) {
        held.add(tr);
        held.addAll(tr.getTransporting());
      }
    }
    if (ForzaStabile.attiva(data, player)) {
      held.addAll(accompagna(proData, calc, del, st, held));
    }
    st.daSeguire.clear();
    st.daSeguire.addAll(st.sbarchi);
    return held;
  }

  /**
   * At the start of the turn (purchase): last round's landings, after the enemy's turn: transports
   * lost, territory still allied.
   */
  static void inizioTurno(final GameState data, final GamePlayer player, final Stato st) {
    final int round = data.getSequence().getRound();
    if (st.daSeguire.isEmpty() || st.daSeguire.get(0).round >= round) {
      return;
    }
    final Set<String> alive = new HashSet<>();
    for (final Territory t : data.getMap().getTerritories()) {
      t.getMatches(Matches.unitIsOwnedBy(player)).forEach(u -> alive.add(u.getId().toString()));
    }
    for (final Sbarco s : st.daSeguire) {
      final Territory t = data.getMap().getTerritoryOrNull(s.bersaglio);
      final JsonObject row = new JsonObject();
      row.addProperty("round_sbarco", s.round);
      row.addProperty("decisione", s.decisione);
      row.addProperty("bersaglio", s.bersaglio);
      row.addProperty("unita_sbarcate", s.sbarcate);
      row.addProperty("trasporti", s.trasporti.size());
      row.addProperty(
          "trasporti_persi", s.trasporti.stream().filter(id -> !alive.contains(id)).count());
      row.addProperty("importante", t != null && ReteSbarchi.importante(t));
      if (s.riga != null && s.riga.has("esito_rete")) {
        row.add("esito_rete", s.riga.get("esito_rete"));
      }
      row.addProperty(
          "ancora_alleato",
          t != null
              && !t.getOwner().isNull()
              && (t.isOwnedBy(player) || player.isAllied(t.getOwner())));
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          "SEGUITO_SBARCO",
          "un round dopo lo sbarco: trasporti persi nel turno nemico, territorio ancora alleato",
          row);
    }
    st.daSeguire.clear();
  }

  // ====================================================================== the estimate

  /** A transport's way to a target this turn: its unload zone and the route there. */
  record Arrivo(Territory zona, Route rotta) {}

  /**
   * FORZA STABILE: after the escorts of the landings and of the gathering, all the rest of the
   * force goes to the main own convoy (a loaded transport counts its cargo too), or toward it.
   * Writes what covers it and what threatens it.
   */
  private static Set<Unit> accompagna(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Stato st,
      final Set<Unit> held) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final IndicazioniP6.Config cfg = IndicazioniP6.Config.get();
    final Map<String, Double> value = new HashMap<>();
    final Set<Territory> zones = new LinkedHashSet<>();
    final List<Unit> all = ForzaSbarco.trasporti(data, player);
    // the convoys that count: with troops on board or that landed this turn; else the empty ones
    final List<Unit> busy =
        all.stream().filter(u -> u.isTransporting() || !u.getUnloaded().isEmpty()).toList();
    // SCORTA SULLA MINACCIA: the empty ones on their way back too (switch off: only without others)
    final boolean points = ScortaMinaccia.attiva(data, player);
    for (final var e : posizioni(data, busy.isEmpty() || points ? all : busy).entrySet()) {
      final List<Unit> units = new ArrayList<>(List.of(e.getKey()));
      units.addAll(e.getKey().getTransporting());
      // a loaded transport counts where its convoy gathers: the force waits there, not at home
      final boolean gathers = e.getKey().isTransporting() && st.roundRaduno == st.round;
      value.merge(
          gathers ? st.ultimoRaduno : e.getValue().getName(),
          (double) tuv(proData, units),
          Double::sum);
      zones.add(e.getValue());
    }
    final Territory base = data.getMap().getTerritoryOrNull(st.ultimoRaduno);
    if (base != null && libera(player).test(base)) {
      zones.add(base);
    }
    if (zones.isEmpty()) {
      return Set.of();
    }
    final Minacce threats = new Minacce(proData, calc, zones);
    final Map<String, Double> win = new HashMap<>();
    for (final Territory z : zones) {
      win.put(z.getName(), vittoriaNemica(proData, calc, threats, z));
    }
    // no convoy at work: the force stays where the next one gathers, if it is not in danger there
    final Territory goal =
        busy.isEmpty()
                && base != null
                && win.containsKey(base.getName())
                && vittoriaConForza(proData, calc, threats, base, held) <= cfg.sogliaScorta()
            ? base
            : data.getMap().getTerritoryOrNull(ForzaStabile.principale(value).orElseThrow());
    final JsonObject row = new JsonObject();
    // the other convoys at risk, the biggest first: the smallest escort that covers them
    final Set<Unit> used = new LinkedHashSet<>(held);
    final JsonArray others = new JsonArray();
    for (final Territory z :
        zones.stream()
            // SCORTA SULLA MINACCIA: every point, the main one too: the ships already there count
            // only if they are kept (switch off: the other convoys at risk)
            .filter(
                z ->
                    points
                        ? !trasportiIn(player, z).isEmpty()
                        : !z.equals(goal) && win.get(z.getName()) > cfg.sogliaScorta())
            .filter(z -> value.containsKey(z.getName()) || !z.equals(base))
            .sorted(
                Comparator.comparingDouble((Territory z) -> -value.getOrDefault(z.getName(), 0.0))
                    .thenComparing(Territory::getName))
            .toList()) {
      final List<Unit> ships =
          z.getMatches(
              Matches.unitIsOwnedBy(player)
                  .and(Matches.unitIsSeaTransportButNotCombatSeaTransport()));
      others.add(
          scorta(proData, calc, threats.tm, threats.enemies, del, z, ships, used, false, cfg));
    }
    row.add("altri_convogli", others);
    if (points) {
      row.addProperty(
          "vuoti_riuniti", riunisci(proData, calc, del, zones, threats, used, cfg.sogliaScorta()));
      row.add("parziali", parziali(proData, calc, del, zones, threats, used, cfg.sogliaScorta()));
    }
    final Set<Unit> moved =
        ForzaStabile.segui(
            data, player, del, goal, used, ScortaBombardieri.flotteMinacciate(proData, calc), row);
    moved.addAll(used);
    final List<Unit> att = threats.attacco(goal);
    row.addProperty("convogli", zones.size());
    row.addProperty("convoglio_tuv", value.getOrDefault(goal.getName(), 0.0));
    row.add("minaccia", TrasportiProtetti.perTipo(att));
    row.addProperty("minaccia_tuv", tuv(proData, att));
    final List<Unit> cover = difesa(player, goal);
    cover.removeIf(Matches.unitIsSeaTransportButNotCombatSeaTransport());
    row.addProperty("scorta_tuv", tuv(proData, cover));
    row.addProperty(
        "scorta_usa_tuv", tuv(proData, cover.stream().filter(u -> u.isOwnedBy(player)).toList()));
    row.addProperty("forza_in_mare_tuv", tuv(proData, ForzaStabile.forza(data, player)));
    row.addProperty("vittoria_nemica_prima", AlleatiR5.round1(win.get(goal.getName())));
    row.addProperty(
        "vittoria_nemica_dopo", AlleatiR5.round1(vittoriaNemica(proData, calc, threats, goal)));
    ForzaStabile.registra(
        data, player, "FORZA_STABILE_SCORTA", "la forza va con il convoglio principale", row);
    return moved;
  }

  private static List<Unit> trasportiIn(final GamePlayer player, final Territory z) {
    return List.copyOf(
        z.getMatches(
            Matches.unitIsOwnedBy(player)
                .and(Matches.unitIsSeaTransportButNotCombatSeaTransport())));
  }

  /**
   * SCORTA SULLA MINACCIA: the empty transports the escorts do not cover join the nearest covered
   * point they still reach. Returns how many.
   */
  private static int riunisci(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Set<Territory> zones,
      final Minacce threats,
      final Set<Unit> used,
      final double limit) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final Map<Territory, Boolean> covered = new LinkedHashMap<>();
    zones.forEach(z -> covered.put(z, vittoriaNemica(proData, calc, threats, z) <= limit));
    int n = 0;
    for (final Territory from : zones) {
      if (covered.get(from)) {
        continue;
      }
      for (final Unit tr : trasportiIn(player, from)) {
        if (tr.isTransporting() || tr.getMovementLeft().intValue() <= 0) {
          continue;
        }
        final Optional<Route> route =
            zones.stream()
                .filter(covered::get)
                .map(z -> data.getMap().getRouteForUnit(from, z, libera(player), tr, player))
                .flatMap(Optional::stream)
                .filter(r -> r.numberOfSteps() <= tr.getMovementLeft().intValue())
                .min(Comparator.comparingInt(Route::numberOfSteps));
        if (route.isPresent()
            && del.performMove(new MoveDescription(List.of(tr), route.get())).isEmpty()) {
          used.add(tr);
          n++;
        }
      }
    }
    return n;
  }

  /**
   * SCORTA SULLA MINACCIA: a point no escort covers against the whole attack gets, from the ships
   * no other point has, the smallest one that covers it against a raid of a few planes or ships, if
   * it is worth less than the transports there: without it one plane sinks them all.
   */
  private static JsonArray parziali(
      final ProData proData,
      final ProOddsCalculator calc,
      final IMoveDelegate del,
      final Set<Territory> zones,
      final Minacce threats,
      final Set<Unit> used,
      final double limit) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final JsonArray out = new JsonArray();
    for (final Territory z :
        zones.stream()
            .filter(z -> !trasportiIn(player, z).isEmpty())
            .sorted(
                Comparator.comparingInt((Territory z) -> -trasportiIn(player, z).size())
                    .thenComparing(Territory::getName))
            .toList()) {
      // what stays here for sure: the ships not kept can still leave with the force
      final List<Unit> base = difesa(player, z);
      base.removeIf(
          u ->
              u.isOwnedBy(player)
                  && !used.contains(u)
                  && u.getMovementLeft().signum() > 0
                  && !Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u));
      final List<Unit> att = threats.attacco(z);
      if (att.isEmpty() || ForzaSbarco.vittoria(proData, calc, z, att, base) <= limit) {
        continue;
      }
      final List<Unit> raid =
          ScortaMinaccia.incursione(
              att, u -> tuv(proData, List.of(u)), ScortaMinaccia.Config.get().incursione());
      final List<Unit> transports = trasportiIn(player, z);
      final List<Unit> convoy = new ArrayList<>(transports);
      convoy.addAll(carico(transports));
      final int worth = tuv(proData, convoy);
      final Set<Unit> busy = new HashSet<>(used);
      busy.addAll(transports);
      final List<List<Unit>> cand =
          ScortaSbarco.candidati(data, player, z, busy, Set.of()).stream()
              .filter(g -> tuv(proData, g) < worth)
              .toList();
      final List<Double> costs = new ArrayList<>();
      cand.forEach(g -> costs.add((double) tuv(proData, g)));
      final ScortaSbarco.Scelta s =
          ScortaSbarco.scortaMinima(
              costs,
              idx -> {
                final List<Unit> def = new ArrayList<>(base);
                idx.forEach(i -> def.addAll(cand.get(i)));
                return ForzaSbarco.vittoria(proData, calc, z, raid, def);
              },
              limit);
      final List<Unit> chosen = new ArrayList<>();
      s.scelti().forEach(i -> chosen.addAll(cand.get(i)));
      final boolean send = s.basta() && !chosen.isEmpty() && tuv(proData, chosen) < worth;
      final List<Unit> moved = send ? muovi(data, player, del, chosen, z) : List.of();
      used.addAll(moved);
      final JsonObject o = new JsonObject();
      o.addProperty("zona", z.getName());
      o.addProperty("trasporti", transports.size());
      o.add("incursione", TrasportiProtetti.perTipo(raid));
      o.add("scorta", TrasportiProtetti.perTipo(moved));
      o.addProperty("candidati", cand.size());
      o.addProperty("vittoria_incursione_prima", AlleatiR5.round1(s.prima()));
      o.addProperty("vittoria_incursione_dopo", AlleatiR5.round1(send ? s.dopo() : s.prima()));
      out.add(o);
    }
    return out;
  }

  /** The enemy's win in {@code z} against every own warship free to go there and the allies. */
  private static double vittoriaConForza(
      final ProData proData,
      final ProOddsCalculator calc,
      final Minacce threats,
      final Territory z,
      final Set<Unit> held) {
    final List<Unit> att = threats.attacco(z);
    if (att.isEmpty()) {
      return 0;
    }
    final List<Unit> def = difesa(proData.getPlayer(), z);
    ScortaSbarco.candidati(proData.getData(), proData.getPlayer(), z, held, Set.of())
        .forEach(g -> g.stream().filter(u -> !def.contains(u)).forEach(def::add));
    return ForzaSbarco.vittoria(proData, calc, z, att, def);
  }

  /** The own and allied units in {@code z} that defend the transports there, transports too. */
  private static List<Unit> difesa(final GamePlayer player, final Territory z) {
    final List<Unit> def =
        new ArrayList<>(
            z.getMatches(
                Matches.unitIsOwnedBy(player).and(Matches.unitIsSea().or(Matches.unitIsAir()))));
    alleatiInZona(player, z).stream().filter(u -> !def.contains(u)).forEach(def::add);
    def.removeIf(
        u ->
            !Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u)
                && !ForzaSbarco.copre(u.getUnitAttachment()));
    return def;
  }

  private static double vittoriaNemica(
      final ProData proData,
      final ProOddsCalculator calc,
      final Minacce threats,
      final Territory z) {
    final List<Unit> att = threats.attacco(z);
    return att.isEmpty()
        ? 0
        : ForzaSbarco.vittoria(proData, calc, z, att, difesa(proData.getPlayer(), z));
  }

  private static Stima stima(
      final ProData proData,
      final ProOddsCalculator calc,
      final GamePlayer player,
      final Territory t,
      final List<Unit> group,
      @Nullable final Rischio risk,
      final Forza f) {
    final List<Unit> cargo = carico(group, f);
    final List<Unit> defenders = t.getMatches(Matches.enemyUnit(player));
    double win;
    double swing;
    if (defenders.stream().noneMatch(Matches.unitIsNotInfrastructure())) {
      win = cargo.isEmpty() ? 0 : 100;
      swing = 0;
    } else {
      final ProBattleResult r =
          calc.calculateBattleResults(proData, t, cargo, defenders, List.of());
      win = r.getWinPercentage();
      swing = r.getTuvSwing();
    }
    final double risk0 = risk == null ? 0 : risk.di(t, group);
    final List<String> ids = group.stream().map(u -> u.getId().toString()).toList();
    return new Stima(t.getName(), ids, cargo.size(), win, valore(proData, player, t), swing, risk0);
  }

  /**
   * The expected loss of the transports exposed after landing on a target: in each unload zone, the
   * enemy's realistic attack against the transports there and every escort that can reach it.
   */
  private static final class Rischio {
    private final ProData proData;
    private final ProOddsCalculator calc;
    private final GamePlayer player;
    private final Map<Territory, Map<Unit, Arrivo>> reach;
    private final Minacce threats;

    /** FORZA STABILE: the escort already needed by the landings made → its zone. */
    private final Map<Unit, Territory> impegnati = new HashMap<>();

    private final Map<Territory, List<Unit>> scrambles = new HashMap<>();

    /** SBARCO COMUNE: a landing is made, the ally's escort is counted only for it. */
    boolean sbarcato;

    /** The zones examined: threat, escort that reaches, enemy's win (for the register). */
    final JsonArray esaminate = new JsonArray();

    Rischio(
        final ProData proData,
        final ProOddsCalculator calc,
        final GamePlayer player,
        final Map<Territory, Map<Unit, Arrivo>> reach,
        final Minacce threats) {
      this.proData = proData;
      this.calc = calc;
      this.player = player;
      this.reach = reach;
      this.threats = threats;
    }

    double di(final Territory t, final List<Unit> group) {
      double out = 0;
      for (final var e : perZona(t, group).entrySet()) {
        out += vittoria(e.getKey(), e.getValue()) / 100.0 * tuv(proData, e.getValue());
      }
      return out;
    }

    /**
     * Step RETE DI SBARCHI (15/12): the enemy's best win against the transports of {@code group}
     * after landing on {@code t}, in the worst of their unload zones (0: none threatened).
     */
    double nemica(final Territory t, final List<Unit> group) {
      double out = 0;
      for (final var e : perZona(t, group).entrySet()) {
        out = Math.max(out, vittoria(e.getKey(), e.getValue()));
      }
      return ForzaStabile.attiva(proData.getData(), player) && intercettato(t, group) ? 100 : out;
    }

    /**
     * FORZA STABILE: whether in an unload zone of {@code group} the enemy planes that scramble
     * there stop the landing even with the free escort (win below {@code soglia_scramble}): then
     * the cargo is lost with it.
     */
    boolean intercettato(final Territory t, final List<Unit> group) {
      for (final var e : perZona(t, group).entrySet()) {
        final Territory z = e.getKey();
        final List<Unit> planes = scramble(z);
        if (planes.isEmpty()) {
          continue;
        }
        final double win = controScramble(z, difensori(z, e.getValue()), planes);
        final JsonObject o = new JsonObject();
        o.addProperty("zona", z.getName());
        o.addProperty("bersaglio", t.getName());
        o.addProperty("trasporti", e.getValue().size());
        o.add("aerei_scramble", TrasportiProtetti.perTipo(planes));
        o.addProperty("vittoria_contro_scramble", AlleatiR5.round1(win));
        esaminate.add(o);
        if (win < ForzaStabile.Config.get().sogliaScramble()) {
          return true;
        }
      }
      return false;
    }

    private List<Unit> scramble(final Territory z) {
      return scrambles.computeIfAbsent(z, x -> scrambleNemico(proData.getData(), player, x));
    }

    /** The win of {@code ours} in the sea battle against the planes that scramble to {@code z}. */
    private double controScramble(
        final Territory z, final List<Unit> ours, final List<Unit> planes) {
      return planes.isEmpty()
          ? 100
          : calc.calculateBattleResults(proData, z, ours, planes, List.of()).getWinPercentage();
    }

    /**
     * The escort of {@code need} sails in the combat move to the zones where enemy planes scramble;
     * elsewhere it follows in the non combat move. Returns the units moved.
     */
    List<Unit> salpa(final IMoveDelegate del, final Map<Unit, Territory> need) {
      final List<Unit> out = new ArrayList<>();
      for (final Territory z : new LinkedHashSet<>(need.values())) {
        if (scramble(z).isEmpty()) {
          continue;
        }
        final List<Unit> units =
            need.entrySet().stream()
                .filter(e -> e.getValue().equals(z))
                .map(Map.Entry::getKey)
                .sorted(Comparator.comparing(u -> u.getId().toString()))
                .toList();
        final List<Unit> moved = muovi(proData.getData(), player, del, units, z);
        out.addAll(moved);
        final JsonObject o = new JsonObject();
        o.addProperty("zona", z.getName());
        o.add("aerei_scramble", TrasportiProtetti.perTipo(scramble(z)));
        o.add("scorta_prevista", TrasportiProtetti.perTipo(units));
        o.add("scorta_con_lo_sbarco", TrasportiProtetti.perTipo(moved));
        esaminate.add(o);
      }
      return out;
    }

    void prenota(final Map<Unit, Territory> need) {
      impegnati.putAll(need);
    }

    /**
     * FORZA STABILE: the smallest escort the landing on {@code t} needs, computed now (before the
     * transports move): against the attack of the enemy's turn and against the planes that
     * scramble. {@link #prenota} books it once the landing is made.
     */
    Map<Unit, Territory> impegno(final Territory t, final List<Unit> group) {
      final Map<Unit, Territory> need = new HashMap<>();
      for (final var e : perZona(t, group).entrySet()) {
        final Territory z = e.getKey();
        final List<Unit> att = threats.attacco(z);
        final List<Unit> planes = scramble(z);
        if (att.isEmpty() && planes.isEmpty()) {
          continue;
        }
        final Set<Unit> busy = new HashSet<>(impegnati.keySet());
        busy.addAll(need.keySet());
        final List<List<Unit>> cand =
            ScortaSbarco.candidati(proData.getData(), player, z, busy, Set.of());
        final List<Double> costs = new ArrayList<>();
        cand.forEach(g -> costs.add((double) tuv(proData, g)));
        final List<Unit> base = new ArrayList<>(e.getValue());
        alleatiInZona(player, z).stream().filter(u -> !base.contains(u)).forEach(base::add);
        impegnati.forEach(
            (u, at) -> {
              if (at.equals(z)) {
                base.add(u);
              }
            });
        final ScortaSbarco.Scelta s =
            ScortaSbarco.scortaMinima(
                costs,
                idx -> {
                  final List<Unit> def = new ArrayList<>(base);
                  idx.forEach(i -> def.addAll(cand.get(i)));
                  final double enemy = ForzaSbarco.vittoria(proData, calc, z, att, def);
                  final double win = controScramble(z, def, planes);
                  final ForzaStabile.Config c = ForzaStabile.Config.get();
                  return win >= c.sogliaScramble()
                      ? enemy
                      : Math.max(enemy, c.sogliaSbarco() + 100 - win);
                },
                ForzaStabile.Config.get().sogliaSbarco());
        if (s.basta()) {
          s.scelti().forEach(i -> cand.get(i).forEach(u -> need.put(u, z)));
        } else {
          cand.forEach(g -> g.forEach(u -> need.put(u, z)));
        }
      }
      return need;
    }

    private Map<Territory, List<Unit>> perZona(final Territory t, final List<Unit> group) {
      final Map<Territory, List<Unit>> byZone = new LinkedHashMap<>();
      final Map<Unit, Arrivo> m = reach.getOrDefault(t, Map.of());
      for (final Unit tr : group) {
        final Arrivo a = m.get(tr);
        if (a != null) {
          byZone.computeIfAbsent(a.zona(), k -> new ArrayList<>()).add(tr);
        }
      }
      return byZone;
    }

    /** The enemy's win in {@code z} against {@code transports} and every escort that reaches. */
    private double vittoria(final Territory z, final List<Unit> transports) {
      final List<Unit> att = threats.attacco(z);
      if (att.isEmpty()) {
        return 0;
      }
      final List<Unit> def = difensori(z, transports);
      // SBARCO COMUNE: the ally's ships that cover the zone in its turn, before the enemy's
      final List<Unit> uk =
          sbarcato ? List.of() : SbarcoComune.scortaInglese(proData.getData(), player, z);
      uk.stream().filter(u -> !def.contains(u)).forEach(def::add);
      final double win = ForzaSbarco.vittoria(proData, calc, z, att, def);
      final JsonObject o = new JsonObject();
      o.addProperty("zona", z.getName());
      o.addProperty("trasporti", transports.size());
      o.addProperty("minaccia_tuv", tuv(proData, att));
      o.addProperty(
          "scorta_tuv", tuv(proData, def.stream().filter(u -> !transports.contains(u)).toList()));
      o.addProperty("vittoria_nemica", AlleatiR5.round1(win));
      if (!uk.isEmpty()) {
        o.add("scorta_inglese", TrasportiProtetti.perTipo(uk));
      }
      esaminate.add(o);
      return win;
    }

    /** {@code transports}, every free escort that reaches {@code z} and the allies there. */
    private List<Unit> difensori(final Territory z, final List<Unit> transports) {
      final List<Unit> def = new ArrayList<>(transports);
      ScortaSbarco.candidati(proData.getData(), player, z, impegnati.keySet(), Set.of())
          .forEach(def::addAll);
      impegnati.forEach(
          (u, at) -> {
            if (at.equals(z)) {
              def.add(u);
            }
          });
      alleatiInZona(player, z).stream().filter(u -> !def.contains(u)).forEach(def::add);
      def.removeIf(
          u ->
              !Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u)
                  && !ForzaSbarco.copre(u.getUnitAttachment()));
      return def;
    }
  }

  /**
   * The planes {@code airbases} can launch: the type's count, since the engine restores it at the
   * start of the battle phase (the unit's own is what the last battles left).
   */
  private static int postiScramble(final Collection<Unit> airbases) {
    int out = 0;
    for (final Unit b : airbases) {
      final int max = b.getUnitAttachment().getMaxScrambleCount();
      if (max < 0) {
        return Integer.MAX_VALUE;
      }
      out += max;
    }
    return out;
  }

  /**
   * The enemy planes that can scramble against a landing from {@code z} by the map's rules (at most
   * the airbases' count per territory, the best first).
   */
  static List<Unit> scrambleNemico(
      final GameState data, final GamePlayer player, final Territory z) {
    final List<Unit> out = new ArrayList<>();
    if (!z.isWater()
        || !games.strategy.triplea.Properties.getScrambleRulesInEffect(data.getProperties())) {
      return out;
    }
    final var byFrom =
        new ScrambleLogic(data, player, z).getUnitsThatCanScrambleByDestination().get(z);
    if (byFrom != null) {
      for (final var e : byFrom.values()) {
        e.getSecond().stream()
            .sorted(
                Comparator.comparingInt((Unit u) -> -u.getUnitAttachment().getDefense(u.getOwner()))
                    .thenComparing(u -> u.getId().toString()))
            .limit(postiScramble(e.getFirst()))
            .forEach(out::add);
      }
    }
    return out;
  }

  /** The enemy's realistic attacks on a set of sea zones (Hard's attack options), computed once. */
  private static final class Minacce {
    private final ProData proData;
    private final ProTerritoryManager tm;
    private final Set<GamePlayer> enemies;
    private final Map<Territory, Double> tuv = new HashMap<>();

    Minacce(final ProData proData, final ProOddsCalculator calc, final Set<Territory> zones) {
      this.proData = proData;
      this.tm = new ProTerritoryManager(calc, proData);
      if (!zones.isEmpty()) {
        tm.populateEnemyAttackOptionsOfEveryEnemy(zones, zones);
      }
      this.enemies = nemici(proData.getData(), proData.getPlayer());
    }

    List<Unit> attacco(final Territory z) {
      return ForzaSbarco.minaccia(tm, z, enemies);
    }

    /** The TUV of the enemy's attack on {@code z} (the zone's danger for the choice). */
    double tuv(final Territory z) {
      return tuv.computeIfAbsent(z, k -> (double) SbarcoConcentrato.tuv(proData, attacco(k)));
    }
  }

  /** The unload zones of the transports of {@code remaining}. */
  private static Set<Territory> zone(
      final Map<Territory, Map<Unit, Arrivo>> reach, final Set<Unit> remaining) {
    final Set<Territory> zones = new LinkedHashSet<>();
    for (final Map<Unit, Arrivo> m : reach.values()) {
      for (final var e : m.entrySet()) {
        if (remaining.contains(e.getKey())) {
          zones.add(e.getValue().zona());
        }
      }
    }
    return zones;
  }

  // ======================================================================== gathering

  /**
   * The gathering: the attack positions (sea zones without enemies from which an unload zone of a
   * valid target is reachable next turn) the force can reach, best first, with the nearest target.
   */
  /** {@code vicine}: SBARCO PRESTO, the zones the force reaches this turn (empty: rule off). */
  record Raduno(
      List<Territory> candidate, Map<Territory, String> bersaglio, List<Territory> vicine) {
    Raduno(final List<Territory> candidate, final Map<Territory, String> bersaglio) {
      this(candidate, bersaglio, List.of());
    }
  }

  private static Optional<Raduno> raduno(
      final ProData proData,
      final GamePlayer player,
      final List<Unit> onBoard,
      final Map<Unit, Territory> where,
      final IndicazioniP6.Config cfg,
      final boolean rete,
      final Map<Territory, String> vicinoTeste) {
    if (onBoard.isEmpty()) {
      return Optional.empty();
    }
    final GameData data = proData.getData();
    // SBARCO UK: while it prepares, the loaded transports go to the port of the home
    final Optional<Territory> casa = CoperturaUk.raduno(data, player);
    if (casa.isPresent()) {
      return Optional.of(new Raduno(List.of(casa.get()), Map.of(casa.get(), casa.get().getName())));
    }
    final Predicate<Territory> free = libera(player);
    final int move =
        onBoard.stream().mapToInt(u -> u.getUnitAttachment().getMovement(player)).min().orElse(0);
    // step PORTATA: the harbour's +1 counted for the strike of the next turn
    final Unit sample = onBoard.get(0);
    // the attack positions and their best target (Hard's value)
    final Map<Territory, Double> value = new HashMap<>();
    final Map<Territory, String> target = new HashMap<>();
    // SBARCO PRESTO: per zone, the best target the cargo beats today (TUV)
    final Map<Territory, Double> beaten = new HashMap<>();
    final int cargo = tuv(proData, carico(onBoard));
    // step CATENA DI SBARCHI: only toward the sector (all the targets if none is in reach)
    final boolean catena =
        CatenaSbarchi.attiva(data, player)
            && data.getMap().getTerritories().stream()
                .anyMatch(
                    t ->
                        bersaglioValido(player, t)
                            && CatenaSbarchi.nelSettore(data, player, t.getName()));
    // SBARCO UK: while the UK lands, only toward the beaches it reaches (all if there is none)
    final Set<String> beaches =
        SbarcoUk.aspettaUsa(data, player)
            ? SbarcoUk.spiagge(data)
            // FRONTE RUSSO: the first landing only toward its coasts (switch off: all)
            : FronteRusso.spiagge(data, player);
    for (final Territory t : data.getMap().getTerritories()) {
      if (!bersaglioValido(player, t)
          || (!beaches.isEmpty() && !beaches.contains(t.getName()))
          || (catena && !CatenaSbarchi.nelSettore(data, player, t.getName()))) {
        continue;
      }
      // step RETE DI SBARCHI: the target's value + the important targets it brings closer
      final double v = rete ? ReteSbarchi.valoreRaduno(proData, t) : valore(proData, player, t);
      final List<Territory> unload =
          data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream().filter(free).toList();
      if (unload.isEmpty()) {
        continue;
      }
      final boolean beats =
          cargo
              > tuv(
                  proData,
                  t.getMatches(Matches.enemyUnit(player).and(Matches.unitIsNotInfrastructure())));
      for (final var e : distanze(data, unload, move + 1, free).entrySet()) {
        // step PORTATA: one zone more from a zone next to a friendly harbour
        if (e.getValue() > move && bonusPorto(data, player, e.getKey(), sample) <= 0) {
          continue;
        }
        if (beats && v > 0) {
          beaten.merge(e.getKey(), v, Math::max);
        }
        if (value.getOrDefault(e.getKey(), -1.0) < v) {
          value.put(e.getKey(), v);
          target.put(e.getKey(), t.getName());
        }
      }
    }
    // step CATENA (catena 3): the loaded force gathers first next to the nodes of the sector, so
    // that it can feed them next turn (above every landing target)
    if (CatenaSbarchi.attiva(data, player)) {
      final double top = value.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
      for (final Territory t : CatenaSbarchi.nodiDaRinforzare(data, player)) {
        final double v = top + 1000 + (rete ? ReteSbarchi.valoreRaduno(proData, t) : 0);
        final List<Territory> unload =
            data.getMap().getNeighbors(t, Matches.territoryIsWater()).stream()
                .filter(free)
                .toList();
        if (unload.isEmpty()) {
          continue;
        }
        for (final var e : distanze(data, unload, move, free).entrySet()) {
          if (value.getOrDefault(e.getKey(), -1.0) < v) {
            value.put(e.getKey(), v);
            target.put(e.getKey(), t.getName());
          }
        }
      }
    }
    // RINFORZA TESTE: one turn from a bridgehead that holds (switch off: none)
    for (final var e : vicinoTeste.entrySet()) {
      if (value.putIfAbsent(e.getKey(), 0.0) == null) {
        target.put(e.getKey(), e.getValue());
      }
    }
    if (value.isEmpty()) {
      return Optional.empty();
    }
    // the force's distances
    final Map<Unit, Map<Territory, Integer>> dist = new HashMap<>();
    for (final Unit tr : onBoard) {
      final Territory from = where.get(tr);
      if (from != null) {
        dist.put(tr, distanze(data, List.of(from), cfg.raggioAvvicinamento(), free));
      }
    }
    final List<Territory> cands = new ArrayList<>(value.keySet());
    final Map<Territory, Integer> reachNow = new HashMap<>();
    final Map<Territory, Integer> sum = new HashMap<>();
    for (final Territory q : cands) {
      int n = 0;
      int s = 0;
      for (final var e : dist.entrySet()) {
        final Integer d = e.getValue().get(q);
        if (d == null) {
          s += 1000;
          continue;
        }
        s += d;
        if (d <= e.getKey().getMovementLeft().intValue()) {
          n++;
        }
      }
      reachNow.put(q, n);
      sum.put(q, s);
    }
    cands.removeIf(q -> sum.get(q) >= 1000 * Math.max(1, dist.size()));
    if (cands.stream().anyMatch(vicinoTeste::containsKey)) {
      cands.removeIf(q -> !vicinoTeste.containsKey(q));
    }
    if (cands.isEmpty()) {
      return Optional.empty();
    }
    if (rete) {
      // step RETE DI SBARCHI: the network value first, not the nearest zone
      cands.sort(
          Comparator.comparingDouble((Territory q) -> -value.get(q))
              .thenComparingInt(q -> -reachNow.get(q))
              .thenComparingInt(sum::get)
              .thenComparing(Territory::getName));
    } else {
      cands.sort(
          Comparator.comparingInt((Territory q) -> -reachNow.get(q))
              .thenComparingInt(sum::get)
              .thenComparingDouble(q -> -value.get(q))
              .thenComparing(Territory::getName));
    }
    final List<Territory> top =
        List.copyOf(cands.subList(0, Math.min(cfg.zoneRaduno(), cands.size())));
    final List<Territory> near =
        SbarcoPresto.attiva(data, player)
            ? SbarcoPresto.vicine(
                SbarcoPresto.ordine(cands, beaten),
                reachNow::get,
                dist.size(),
                SbarcoPresto.Config.get())
            : List.of();
    return Optional.of(new Raduno(top, target, near));
  }

  /**
   * Step ORCHESTRATORE OVEST: the movement a friendly harbour next to {@code zone} gives to units
   * of {@code sample}'s type (0 without one; a damaged harbour gives nothing).
   */
  static int bonusPorto(
      final GameState data, final GamePlayer player, final Territory zone, final Unit sample) {
    return Portata.bonus(data, sample, zone);
  }

  /** The first candidate the force holds in (threat with every escort at most the threshold). */
  private static Territory scegliRaduno(
      final ProData proData,
      final ProOddsCalculator calc,
      final ProTerritoryManager tm,
      final Set<GamePlayer> enemies,
      final Raduno r,
      final List<Unit> onBoard,
      final Set<Unit> held,
      final IndicazioniP6.Config cfg) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    Territory best = r.candidate().get(0);
    double bestWin = Double.MAX_VALUE;
    // SBARCO PRESTO: first the zones the force reaches this turn, if it holds there
    final List<Territory> order = new ArrayList<>(r.vicine());
    order.addAll(r.candidate());
    for (int i = 0; i < order.size(); i++) {
      final Territory q = order.get(i);
      final List<Unit> att = ForzaSbarco.minaccia(tm, q, enemies);
      final List<Unit> def = new ArrayList<>(onBoard);
      final Set<Unit> busy = new HashSet<>(held);
      busy.addAll(onBoard);
      ScortaSbarco.candidati(data, player, q, busy, Set.of()).forEach(def::addAll);
      alleatiInZona(player, q).stream().filter(u -> !def.contains(u)).forEach(def::add);
      def.removeIf(
          u ->
              !Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u)
                  && !ForzaSbarco.copre(u.getUnitAttachment()));
      final double w = ForzaSbarco.vittoria(proData, calc, q, att, def);
      if (w <= cfg.sogliaScorta()) {
        return q;
      }
      if (i >= r.vicine().size() && w < bestWin - 1e-9) {
        bestWin = w;
        best = q;
      }
    }
    return best;
  }

  /**
   * The escort of {@code transports} in {@code z}: the smallest that is enough among the own
   * warships that reach it this turn (not held yet); if none is enough: every one of them when
   * {@code loaded} (the troops are on board), none for empty transports (they are Hard's again).
   * Moves it, adds it to {@code held}; returns the row.
   */
  static JsonObject scorta(
      final ProData proData,
      final ProOddsCalculator calc,
      final ProTerritoryManager tm,
      final Set<GamePlayer> enemies,
      final IMoveDelegate del,
      final Territory z,
      final List<Unit> transports,
      final Set<Unit> held,
      final boolean loaded,
      final IndicazioniP6.Config cfg) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    final List<Unit> att = ForzaSbarco.minaccia(tm, z, enemies);
    final List<Unit> base = new ArrayList<>(transports);
    alleatiInZona(player, z).stream().filter(u -> !base.contains(u)).forEach(base::add);
    base.removeIf(
        u ->
            !Matches.unitIsSeaTransportButNotCombatSeaTransport().test(u)
                && !ForzaSbarco.copre(u.getUnitAttachment()));
    // SCORTA SULLA MINACCIA: the escort already given to this zone counts (switch off: not counted)
    if (ScortaMinaccia.attiva(data, player)) {
      z
          .getMatches(
              Matches.unitIsOwnedBy(player).and(Matches.unitIsSea().or(Matches.unitIsAir())))
          .stream()
          .filter(u -> held.contains(u) && !base.contains(u))
          .filter(u -> !Matches.unitIsSea().test(u) || ForzaSbarco.copre(u.getUnitAttachment()))
          .forEach(base::add);
    }
    final Set<Unit> busy = new HashSet<>(held);
    busy.addAll(transports);
    final List<List<Unit>> cand = ScortaSbarco.candidati(data, player, z, busy, Set.of());
    final List<Double> costs = new ArrayList<>();
    cand.forEach(g -> costs.add((double) tuv(proData, g)));
    final ScortaSbarco.Scelta s =
        ScortaSbarco.scortaMinima(
            costs,
            idx -> {
              final List<Unit> def = new ArrayList<>(base);
              idx.forEach(i -> def.addAll(cand.get(i)));
              return ForzaSbarco.vittoria(proData, calc, z, att, def);
            },
            cfg.sogliaScorta());
    final List<Unit> chosen = new ArrayList<>();
    if (s.basta()) {
      s.scelti().forEach(i -> chosen.addAll(cand.get(i)));
    } else if (loaded) {
      cand.forEach(chosen::addAll);
    }
    final List<Unit> moved = muovi(data, player, del, chosen, z);
    held.addAll(moved);
    final JsonObject o = new JsonObject();
    o.addProperty("zona", z.getName());
    o.addProperty("trasporti", transports.size());
    o.add("minaccia", TrasportiProtetti.perTipo(att));
    o.addProperty("minaccia_tuv", tuv(proData, att));
    o.addProperty("vittoria_nemica_prima", AlleatiR5.round1(s.prima()));
    o.addProperty("vittoria_nemica_con_tutta_la_scorta", AlleatiR5.round1(s.conTutti()));
    o.addProperty("scorta_basta", s.basta());
    o.add("scorta", TrasportiProtetti.perTipo(moved));
    o.addProperty(
        "vittoria_nemica_dopo",
        AlleatiR5.round1(s.basta() ? s.dopo() : loaded ? s.conTutti() : s.prima()));
    return o;
  }

  /** Moves {@code units} (ships first, then the planes) into {@code z}; returns those there. */
  static List<Unit> muovi(
      final GameData data,
      final GamePlayer player,
      final IMoveDelegate del,
      final List<Unit> units,
      final Territory z) {
    final List<Unit> arrived = new ArrayList<>();
    final Map<Territory, List<Unit>> byFrom = new LinkedHashMap<>();
    final Map<Unit, Territory> at = posizioni(data, units);
    units.forEach(u -> byFrom.computeIfAbsent(at.get(u), k -> new ArrayList<>()).add(u));
    for (final var g : byFrom.entrySet()) {
      final Territory from = g.getKey();
      if (from == null) {
        continue;
      }
      if (from.equals(z)) {
        arrived.addAll(g.getValue());
        continue;
      }
      final Optional<Route> r =
          data.getMap()
              .getRoute(from, z, ProMatches.territoryCanMoveSeaUnitsThrough(player, false));
      if (r.isEmpty()) {
        continue;
      }
      final List<Unit> ships = g.getValue().stream().filter(Matches.unitIsSea()).toList();
      final List<Unit> planes = g.getValue().stream().filter(Matches.unitIsAir()).toList();
      final Set<Unit> sailing = new LinkedHashSet<>(ships);
      // TRASPORTI AL SICURO: the engine refuses a transport that leaves its cargo; only the convoy
      // born overseas takes it along, the other loaded transports stay as with the switch off
      if (SbarcoUk.alSicuro(data, player)) {
        ships.stream()
            .filter(CoperturaUk::delConvoglio)
            .forEach(u -> sailing.addAll(u.getTransporting()));
      }
      if (!ships.isEmpty()
          && del.performMove(new MoveDescription(List.copyOf(sailing), r.get())).isEmpty()) {
        arrived.addAll(ships);
      }
      for (final Unit pl : planes) {
        if (del.performMove(new MoveDescription(List.of(pl), r.get())).isEmpty()) {
          arrived.add(pl);
        }
      }
    }
    return arrived;
  }

  // ========================================================================== helpers

  /** The nation's transports with only its own land units on board, in sea zones. */
  static List<Unit> caricati(final GameState data, final GamePlayer player) {
    final List<Unit> out = new ArrayList<>();
    for (final Unit tr : ForzaSbarco.trasporti(data, player)) {
      final List<Unit> cargo = tr.getTransporting();
      if (!cargo.isEmpty() && cargo.stream().allMatch(u -> u.isOwnedBy(player))) {
        out.add(tr);
      }
    }
    return out;
  }

  /** The cargo of {@code transports}. */
  static List<Unit> carico(final Collection<Unit> transports) {
    final List<Unit> out = new ArrayList<>();
    transports.forEach(t -> out.addAll(t.getTransporting()));
    return out;
  }

  static List<Unit> carico(final Collection<Unit> transports, final Forza f) {
    final List<Unit> out = new ArrayList<>();
    transports.forEach(t -> out.addAll(f.carico(t)));
    return out;
  }

  /** The planned load of an empty transport at a base. */
  record Carico(Territory base, List<Unit> truppe) {}

  /**
   * The force of the turn: loaded transports (real cargo) and transports at the bases (planned).
   */
  static final class Forza {
    private final Map<Unit, Carico> allaBase;

    Forza(final Map<Unit, Carico> allaBase) {
      this.allaBase = allaBase;
    }

    boolean allaBase(final Unit tr) {
      return allaBase.containsKey(tr);
    }

    Territory base(final Unit tr) {
      return allaBase.get(tr).base();
    }

    List<Unit> carico(final Unit tr) {
      final Carico c = allaBase.get(tr);
      return c == null ? tr.getTransporting() : c.truppe();
    }

    /** The key of the wait: the transport, or the base for a force still at a base. */
    String chiave(final Unit tr) {
      final Carico c = allaBase.get(tr);
      return c == null ? tr.getId().toString() : "base:" + c.base().getName();
    }
  }

  /**
   * The force at the bases (extension agreed with Matteo, step P6): own troops in a friendly base
   * (own or allied land, not an own capital, with no land neighbor held by an enemy at war: they
   * can act only by sea) and the own empty transports not moved yet in a sea zone next to it
   * without enemies; each transport filled with the base's troops (biggest transport cost first,
   * then the strongest attack). A transport serves one base.
   */
  static Map<Unit, Carico> allaBase(final GameState data, final GamePlayer player) {
    final Map<Unit, Carico> out = new LinkedHashMap<>();
    final Set<Territory> capitals =
        new HashSet<>(TerritoryAttachment.getAllCapitals(player, data.getMap()));
    final Predicate<Territory> free = libera(player);
    for (final Territory b :
        data.getMap().getTerritories().stream()
            .filter(t -> !t.isWater())
            .sorted(Comparator.comparing(Territory::getName))
            .toList()) {
      if (b.getOwner().isNull()
          || !(b.isOwnedBy(player) || player.isAllied(b.getOwner()))
          || capitals.contains(b)
          || data.getMap().getNeighbors(b, Matches.territoryIsLand()).stream()
              .anyMatch(n -> bersaglioValido(player, n))) {
        continue;
      }
      final List<Unit> troops =
          new ArrayList<>(
              b
                  .getMatches(
                      Matches.unitIsOwnedBy(player)
                          .and(Matches.unitIsLand())
                          .and(Matches.unitIsNotInfrastructure())
                          .and(Matches.unitIsAaForAnything().negate())
                          .and(u -> u.getUnitAttachment().getTransportCost() > 0)
                          .and(u -> u.getMovementLeft().signum() > 0))
                  .stream()
                  .sorted(
                      Comparator.comparingInt((Unit u) -> -u.getUnitAttachment().getTransportCost())
                          .thenComparingInt(u -> -u.getUnitAttachment().getAttack(player))
                          .thenComparing(u -> u.getId().toString()))
                  .toList());
      if (troops.isEmpty()) {
        continue;
      }
      for (final Territory z :
          data.getMap().getNeighbors(b, Matches.territoryIsWater()).stream()
              .filter(free)
              .sorted(Comparator.comparing(Territory::getName))
              .toList()) {
        for (final Unit tr :
            z
                .getMatches(
                    Matches.unitIsOwnedBy(player)
                        .and(Matches.unitIsSeaTransportButNotCombatSeaTransport()))
                .stream()
                .sorted(Comparator.comparing(u -> u.getId().toString()))
                .toList()) {
          if (troops.isEmpty()
              || out.containsKey(tr)
              || tr.isTransporting()
              || !tr.getUnloaded().isEmpty()
              || tr.getAlreadyMoved().signum() != 0) {
            continue;
          }
          int room = tr.getUnitAttachment().getTransportCapacity();
          final List<Unit> picked = new ArrayList<>();
          for (final Unit u : new ArrayList<>(troops)) {
            final int c = u.getUnitAttachment().getTransportCost();
            if (c <= room) {
              picked.add(u);
              troops.remove(u);
              room -= c;
            }
          }
          if (!picked.isEmpty()) {
            out.put(tr, new Carico(b, List.copyOf(picked)));
          }
        }
      }
    }
    return out;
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

  /** Sea zones a transport can cross or end in: no enemy unit, passable. */
  static Predicate<Territory> libera(final GamePlayer player) {
    return x ->
        x.isWater()
            && ProMatches.territoryCanMoveSeaUnitsThrough(player, false).test(x)
            && !x.anyUnitsMatch(Matches.enemyUnit(player));
  }

  /** Sea zones within {@code max} moves of {@code starts} through {@code free} zones. */
  static Map<Territory, Integer> distanze(
      final GameState data,
      final Collection<Territory> starts,
      final int max,
      final Predicate<Territory> free) {
    final Map<Territory, Integer> out = new LinkedHashMap<>();
    final Deque<Territory> queue = new ArrayDeque<>();
    for (final Territory s : starts) {
      if (out.putIfAbsent(s, 0) == null) {
        queue.add(s);
      }
    }
    while (!queue.isEmpty()) {
      final Territory x = queue.poll();
      final int d = out.get(x);
      if (d >= max) {
        continue;
      }
      for (final Territory n : data.getMap().getNeighbors(x, Matches.territoryIsWater())) {
        if (!out.containsKey(n) && free.test(n)) {
          out.put(n, d + 1);
          queue.add(n);
        }
      }
    }
    return out;
  }

  /**
   * For each valid target, the loaded transports that reach one of its unload zones this turn (a
   * sea zone next to it without enemies, through zones without enemies, canals checked).
   */
  /**
   * Step RETE DI SBARCHI (15/12): every free sea zone a transport of {@code loaded} can reach this
   * turn next to a valid target (the candidates of the unload zone).
   */
  private static Set<Territory> zoneRaggiungibili(
      final GameData data,
      final GamePlayer player,
      final List<Unit> loaded,
      final Map<Unit, Territory> where,
      final Forza f) {
    final Predicate<Territory> free = libera(player);
    final Set<Territory> out = new LinkedHashSet<>();
    for (final Unit tr : loaded) {
      final Territory from = where.get(tr);
      if (from == null) {
        continue;
      }
      final int mv = tr.getMovementLeft().intValue();
      for (final Territory u : distanze(data, List.of(from), mv, free).keySet()) {
        if (free.test(u)
            && data.getMap().getNeighbors(u, Matches.territoryIsLand()).stream()
                .anyMatch(t -> bersaglioValido(player, t))) {
          out.add(u);
        }
      }
    }
    return out;
  }

  /**
   * Every valid target each transport of {@code loaded} reaches this turn, with its unload zone:
   * the nearest one; with {@code pericolo} (step RETE DI SBARCHI) the least threatened one first.
   */
  private static Map<Territory, Map<Unit, Arrivo>> raggiunge(
      final GameData data,
      final GamePlayer player,
      final List<Unit> loaded,
      final Map<Unit, Territory> where,
      final Forza f,
      @Nullable final ToDoubleFunction<Territory> pericolo) {
    final Predicate<Territory> free = libera(player);
    final Map<Territory, Map<Unit, Arrivo>> out = new LinkedHashMap<>();
    for (final Unit tr : loaded) {
      final Territory from = where.get(tr);
      if (from == null) {
        continue;
      }
      final int mv = tr.getMovementLeft().intValue();
      final List<Unit> units = new ArrayList<>(List.of(tr));
      units.addAll(f.carico(tr));
      final Map<Territory, Integer> d = distanze(data, List.of(from), mv, free);
      final Map<Territory, Arrivo> best = new HashMap<>();
      for (final var e : d.entrySet()) {
        final Territory u = e.getKey();
        if (!free.test(u)) {
          continue;
        }
        final List<Territory> targets =
            data.getMap().getNeighbors(u, Matches.territoryIsLand()).stream()
                .filter(t -> bersaglioValido(player, t))
                .toList();
        if (targets.isEmpty()) {
          continue;
        }
        final Route route;
        if (u.equals(from)) {
          route = new Route(from);
        } else {
          final Optional<Route> r = data.getMap().getRouteForUnits(from, u, free, units, player);
          if (r.isEmpty() || r.get().numberOfSteps() > mv) {
            continue;
          }
          route = r.get();
        }
        for (final Territory t : targets) {
          final Arrivo a = best.get(t);
          if (a == null || meglio(u, route, a, pericolo)) {
            best.put(t, new Arrivo(u, route));
          }
        }
      }
      best.forEach((t, a) -> out.computeIfAbsent(t, k -> new LinkedHashMap<>()).put(tr, a));
    }
    return out;
  }

  private static boolean meglio(
      final Territory zone,
      final Route route,
      final Arrivo current,
      @Nullable final ToDoubleFunction<Territory> pericolo) {
    if (pericolo != null) {
      final int c =
          Double.compare(pericolo.applyAsDouble(zone), pericolo.applyAsDouble(current.zona()));
      if (c != 0) {
        return c < 0;
      }
    }
    return route.numberOfSteps() < current.rotta().numberOfSteps();
  }

  /** The route from {@code from} toward {@code z}: all of it if in reach, else as far as it can. */
  static Optional<Route> rottaVerso(
      final GameData data,
      final GamePlayer player,
      final Territory from,
      final Territory z,
      final List<Unit> units) {
    if (from.equals(z)) {
      return Optional.of(new Route(from));
    }
    final Predicate<Territory> free = libera(player);
    final Optional<Route> r = data.getMap().getRouteForUnits(from, z, free, units, player);
    if (r.isEmpty()) {
      return Optional.empty();
    }
    final int mv = units.get(0).getMovementLeft().intValue();
    if (r.get().numberOfSteps() <= mv) {
      return r;
    }
    if (mv <= 0) {
      return Optional.empty();
    }
    final List<Territory> steps = r.get().getSteps();
    return Optional.of(new Route(from, steps.subList(0, mv)));
  }

  private static List<Map.Entry<Territory, Map<Unit, Arrivo>>> ordinati(
      final Map<Territory, Map<Unit, Arrivo>> reach) {
    return reach.entrySet().stream()
        .sorted(Comparator.comparing(e -> e.getKey().getName()))
        .toList();
  }

  private static List<Unit> gruppo(final Map<Unit, Arrivo> m, final Set<Unit> remaining) {
    return m.keySet().stream()
        .filter(remaining::contains)
        .sorted(Comparator.comparing(u -> u.getId().toString()))
        .toList();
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

  private static List<Unit> alleatiInZona(final GamePlayer player, final Territory z) {
    final List<Unit> out = new ArrayList<>();
    for (final Unit u : z.getUnits()) {
      if (!u.isOwnedBy(player)
          && player.isAllied(u.getOwner())
          && (Matches.unitIsSea().test(u) || Matches.unitIsAir().test(u))) {
        out.add(u);
      }
    }
    return out;
  }

  private static int tuv(final ProData proData, final Collection<Unit> units) {
    int s = 0;
    for (final Unit u : units) {
      s += proData.getUnitValueMap().getInt(u.getType());
    }
    return s;
  }

  private static JsonObject json(final Stima s) {
    final JsonObject o = new JsonObject();
    o.addProperty("territorio", s.bersaglio());
    o.addProperty("valore", AlleatiR5.round1(s.valore()));
    o.addProperty("vittoria_pct", AlleatiR5.round1(s.vittoria()));
    o.addProperty("unita", s.unita());
    o.addProperty("trasporti", s.trasporti().size());
    o.addProperty("tuv_swing", AlleatiR5.round1(s.tuvSwing()));
    o.addProperty("rischio_trasporti", AlleatiR5.round1(s.rischio()));
    o.addProperty("scambio", AlleatiR5.round1(s.scambio()));
    return o;
  }
}
