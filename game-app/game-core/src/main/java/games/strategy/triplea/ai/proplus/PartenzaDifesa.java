package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.strategy.engine.data.Route;
import games.strategy.engine.data.Territory;
import games.strategy.engine.data.Unit;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.data.ProBattleResult;
import games.strategy.triplea.ai.pro.util.ProMatches;
import games.strategy.triplea.ai.pro.util.ProOddsCalculator;
import games.strategy.triplea.ai.proplus.AvanzataMassa.Config;
import games.strategy.triplea.ai.proplus.AvanzataMassa.Portata;
import games.strategy.triplea.ai.proplus.AvanzataMassa.Risposta;
import games.strategy.triplea.attachments.TerritoryAttachment;
import games.strategy.triplea.delegate.Matches;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * PARTENZA DIFESA (29/12), switch {@code partenza_difesa}, off, in no box, only with {@code
 * avanzata_massa}: the mass advance does not give away the place it starts from. Measured before
 * (400 games): 80% of the departures of a force of 10 or more are advances of {@link
 * AvanzataMassa}, and the enemy takes the place left back at once in 36% of the cases (4% when the
 * force stays).
 *
 * <ol>
 *   <li>A place that holds now and would not after the departure keeps the smallest guard with
 *       which it holds, counting the allies that stay. Holding is only the retake here: two
 *       infantry are always dear to take back, and the place is lost all the same.
 *   <li>When the attack does not win or the target does not hold without the guards, the whole
 *       force goes only if the target is worth {@code fattore_scambio} times the places uncovered;
 *       otherwise the next target, or nobody moves.
 *   <li>Who follows an advanced force leaves the same guards, except what that force needs to hold.
 * </ol>
 */
final class PartenzaDifesa {
  private PartenzaDifesa() {}

  /**
   * Who really goes, and the guards that stay (out of every other move of the turn); {@code parte}
   * false: the advance is not worth the places uncovered.
   */
  record Esito(boolean parte, Set<Unit> vanno, Set<Unit> guardie, JsonArray righe) {}

  /** One place left: the guard that keeps it, null when not even the whole force does. */
  private record Partenza(Territory da, List<Unit> guardia, JsonObject riga) {}

  /** The trade is worth it (pure). */
  static boolean conviene(final double preso, final double scoperti, final double fattore) {
    return preso >= fattore * scoperti;
  }

  /**
   * What a place is worth to whoever holds it: production (twice with a factory), victory city and
   * capital, as in {@link SbarcoConcentrato#valore} without the national objectives. With those
   * Southern France was always worth twice Normandy, and the force went back and forth.
   */
  static double valore(final Territory t) {
    final IndicazioniP6.Config p6 = IndicazioniP6.Config.get();
    final Optional<TerritoryAttachment> ta = TerritoryAttachment.get(t);
    final double prod = TerritoryAttachment.getProduction(t);
    final int factory = ProMatches.territoryHasInfraFactoryAndIsLand().test(t) ? 1 : 0;
    final boolean capital = ta.map(TerritoryAttachment::isCapital).orElse(false);
    return 3.0
        * (prod * (1 + factory)
            + ta.map(TerritoryAttachment::getVictoryCity).orElse(0) * p6.valoreCittaVittoria()
            + (capital ? prod * p6.moltiplicatoreCapitale() : 0));
  }

  /**
   * The attack on {@code t} with {@code all} (land and air). {@code followers}: the allies that
   * will leave their place to join.
   */
  static Esito attacco(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Map<Unit, Route> all,
      final Collection<Unit> followers,
      final Config c) {
    final JsonArray rows = new JsonArray();
    final Set<Unit> beaten = new HashSet<>(t.getMatches(Matches.enemyUnit(proData.getPlayer())));
    final List<Partenza> left = partenze(proData, calc, all, followers, beaten, c, rows);
    final Set<Unit> full = new LinkedHashSet<>(all.keySet());
    if (left.isEmpty()) {
      return new Esito(true, full, Set.of(), rows);
    }
    final Set<Unit> light = new LinkedHashSet<>(full);
    left.forEach(p -> light.removeAll(p.guardia()));
    if (light.stream().anyMatch(Matches.unitIsLand())
        && tiene(proData, calc, t, light, followers, c)) {
      esito(left, "guardia");
      final Set<Unit> stay = new LinkedHashSet<>(full);
      stay.removeAll(light);
      return new Esito(true, light, stay, rows);
    }
    double lost = 0;
    for (final Partenza p : left) {
      lost += valore(p.da());
    }
    final boolean worth = conviene(valore(t), lost, c.fattoreScambio());
    esito(left, worth ? "scambio" : "scopre");
    left.forEach(
        p -> {
          p.riga().addProperty("valore_posto", AlleatiR5.round1(valore(p.da())));
          p.riga().addProperty("valore_bersaglio", AlleatiR5.round1(valore(t)));
        });
    return new Esito(worth, full, Set.of(), rows);
  }

  /** Who joins the force that stands in {@code t}, which holds with all of {@code force}. */
  static Esito segue(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final List<Unit> there,
      final Map<Unit, Route> force,
      final Risposta with,
      final Config c) {
    final JsonArray rows = new JsonArray();
    final List<Partenza> left = partenze(proData, calc, force, List.of(), Set.of(), c, rows);
    final Set<Unit> full = new LinkedHashSet<>(force.keySet());
    if (left.isEmpty()) {
      return new Esito(true, full, Set.of(), rows);
    }
    // the guards go last, only as many as the force ahead needs
    final Set<Unit> order = new LinkedHashSet<>(full);
    left.forEach(p -> order.removeAll(p.guardia()));
    final int free = order.size();
    left.forEach(p -> order.addAll(p.guardia()));
    final int need = AvanzataMassa.servono(proData, calc, t, there, order, with, c).size();
    final Set<Unit> go = new LinkedHashSet<>(List.copyOf(order).subList(0, Math.max(free, need)));
    esito(left, need <= free ? "guardia" : "serve_avanti");
    order.removeAll(go);
    return new Esito(true, go, order, rows);
  }

  private static void esito(final List<Partenza> left, final String what) {
    left.forEach(p -> p.riga().addProperty("esito", what));
  }

  /** The attack without the guards still wins and holds. */
  private static boolean tiene(
      final ProData proData,
      final ProOddsCalculator calc,
      final Territory t,
      final Set<Unit> force,
      final Collection<Unit> followers,
      final Config c) {
    final List<Unit> defenders = t.getMatches(Matches.enemyUnit(proData.getPlayer()));
    final boolean empty = defenders.stream().noneMatch(Matches.unitIsNotInfrastructure());
    final ProBattleResult b =
        empty
            ? null
            : calc.calculateBattleResults(proData, t, List.copyOf(force), defenders, List.of());
    final List<Unit> holding =
        new ArrayList<>(AvanzataMassa.terra(b == null ? force : b.getAverageAttackersRemaining()));
    holding.addAll(followers);
    final Risposta r = AvanzataMassa.risposta(proData, calc, t, holding);
    return AvanzataMassa.avanza(b == null ? 100 : b.getWinPercentage(), r.ripresa(), r.costo(), c);
  }

  /** The places that hold now and not after the departure, with the guard each needs. */
  private static List<Partenza> partenze(
      final ProData proData,
      final ProOddsCalculator calc,
      final Map<Unit, Route> force,
      final Collection<Unit> followers,
      final Set<Unit> beaten,
      final Config c,
      final JsonArray rows) {
    final Map<Territory, List<Unit>> from = new LinkedHashMap<>();
    force.forEach(
        (u, r) -> {
          if (Matches.unitIsLand().test(u)) {
            from.computeIfAbsent(r.getStart(), x -> new ArrayList<>()).add(u);
          }
        });
    final List<Partenza> out = new ArrayList<>();
    for (final var e : from.entrySet()) {
      final Territory s = e.getKey();
      final List<Unit> leaving = e.getValue();
      final List<Unit> now =
          AvanzataMassa.terra(s.getMatches(Matches.enemyUnit(proData.getPlayer()).negate()));
      final List<Unit> stay = new ArrayList<>(now);
      stay.removeAll(leaving);
      stay.removeAll(followers);
      final Portata every = AvanzataMassa.inPortata(proData, calc, s, beaten);
      final Risposta first = AvanzataMassa.risposta(proData, calc, s, now, every);
      // STIMA DUE NEMICI: a place that falls to two enemies is judged as with one, not left open
      final boolean one =
          first.solaPiuForte() != null
              && first.ripresa() > c.sogliaTenuta() + TieniTesta.Config.get().margineConferma();
      final Portata reach = one ? every.unNemico() : every;
      final Risposta before = one ? AvanzataMassa.risposta(proData, calc, s, now, reach) : first;
      final Risposta after = AvanzataMassa.risposta(proData, calc, s, stay, reach);
      final JsonObject o = new JsonObject();
      o.addProperty("da", s.getName());
      o.addProperty("partono", leaving.size());
      o.addProperty("restano", stay.size());
      o.addProperty("ripresa_prima", AlleatiR5.round1(before.ripresa()));
      o.addProperty("ripresa_dopo", AlleatiR5.round1(after.ripresa()));
      if (after.solaPiuForte() != null) {
        o.addProperty("ripresa_dopo_un_nemico", AlleatiR5.round1(after.solaPiuForte().ripresa()));
      }
      if (one) {
        o.addProperty("ripresa_prima_due_nemici", AlleatiR5.round1(first.ripresa()));
      }
      if (before.solaPiuForte() != null) {
        o.addProperty("ripresa_prima_un_nemico", AlleatiR5.round1(before.solaPiuForte().ripresa()));
      }
      rows.add(o);
      // the ally that left just before counted on these troops to stay at the edge of the threshold
      final double limit =
          c.sogliaTenuta()
              + (before.ripresa() > c.sogliaTenuta()
                  ? TieniTesta.Config.get().margineConferma()
                  : 0);
      if (before.ripresa() > limit) {
        o.addProperty("esito", "non_reggeva");
        continue;
      }
      if (after.ripresa() <= limit) {
        o.addProperty("esito", "difesa");
        continue;
      }
      final int k =
          TieniTesta.minimo(
              leaving.size(),
              n -> {
                final List<Unit> def = new ArrayList<>(stay);
                def.addAll(leaving.subList(0, n));
                return AvanzataMassa.risposta(proData, calc, s, def, reach).ripresa();
              },
              limit);
      final List<Unit> guard = List.copyOf(leaving.subList(0, k < 0 ? leaving.size() : k));
      o.addProperty("guardia", guard.size());
      o.addProperty("guardia_basta", k >= 0);
      out.add(new Partenza(s, guard, o));
    }
    return out;
  }
}
