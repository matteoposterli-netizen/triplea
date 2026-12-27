package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.strategy.engine.data.GameData;
import games.strategy.engine.data.GamePlayer;
import games.strategy.engine.data.GameState;
import games.strategy.engine.data.Territory;
import games.strategy.triplea.ai.pro.ProData;
import games.strategy.triplea.ai.pro.ProPurchaseOrders;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;

/**
 * QUOTA OVEST UK (24/12, Matteo), switch {@code quota_ovest_uk}, off, in no box, data {@value
 * #RESOURCE}: {@code quota} percent of the UK's PUs buy troops at London and the transports they
 * need, before every other order; the rest stays with the rules of before. A transport is bought
 * only when the troops waiting, but for the garrison, are more than the ships in reach carry.
 */
public final class QuotaOvestUk {
  private QuotaOvestUk() {}

  public static final String RESOURCE = "proplus/strategia/quota-ovest-uk.json";
  static final String TIPO = "quota_ovest_uk";

  /** The purchase rows of the turn (the purchase may be planned on a copy of the game). */
  private static final Map<String, JsonObject> PENDENTI = new HashMap<>();

  record Config(
      String nazione,
      double quota,
      List<String> truppe,
      List<String> casa,
      int distanzaCasa,
      int guarnigione,
      int truppePerTrasporto,
      List<String> piazzamento) {

    private static @Nullable Config cache;

    static synchronized Config get() {
      if (cache == null) {
        try (InputStream in = QuotaOvestUk.class.getClassLoader().getResourceAsStream(RESOURCE)) {
          if (in == null) {
            throw new IllegalStateException("manca " + RESOURCE);
          }
          cache =
              parse(
                  JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                      .getAsJsonObject());
        } catch (final IOException e) {
          throw new IllegalStateException("File della quota ovest non valido: " + e, e);
        }
      }
      return cache;
    }

    static Config parse(final JsonObject o) {
      final JsonObject p = o.getAsJsonObject("parametri");
      return new Config(
          v(o, "nazione").getAsString(),
          v(p, "quota").getAsDouble(),
          strings(v(p, "truppe")),
          strings(v(p, "casa")),
          v(p, "distanza_casa").getAsInt(),
          v(p, "guarnigione").getAsInt(),
          v(p, "truppe_per_trasporto").getAsInt(),
          strings(v(p, "piazzamento")));
    }

    private static JsonElement v(final JsonObject o, final String key) {
      return o.getAsJsonObject(key).get("valore");
    }

    private static List<String> strings(final JsonElement e) {
      final List<String> out = new ArrayList<>();
      e.getAsJsonArray().forEach(x -> out.add(x.getAsString()));
      return List.copyOf(out);
    }
  }

  static boolean attiva(@Nullable final GameState data, @Nullable final GamePlayer player) {
    return data != null
        && player != null
        && player.getName().equals(Config.get().nazione())
        && TrasportiUsa.acceso(data, player, StrategaInterruttori.QUOTA_OVEST_UK);
  }

  /** The western share first, then {@code base}'s orders; {@code base} unchanged when off. */
  public static Optional<ProPurchaseOrders> ordini(
      final ProData proData, final Optional<ProPurchaseOrders> base) {
    final GameData data = proData.getData();
    final GamePlayer player = proData.getPlayer();
    try {
      return attiva(data, player) ? Optional.of(ordini(data, player, base)) : base;
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] QUOTA OVEST UK, acquisto: " + e);
      return base;
    }
  }

  static ProPurchaseOrders ordini(
      final GameData data, final GamePlayer player, final Optional<ProPurchaseOrders> base) {
    final Config c = Config.get();
    final Map<String, Integer> costs = Impegno.costiAcquisto(data, player);
    // EGITTO UK: first the troops for the factory of the African base (switch off: nothing)
    final List<ProPurchaseOrders.Mandatory> africa = EgittoUk.ordini(data, player);
    int pus = Math.max(0, player.getResources().getQuantity("PUs") - EgittoUk.spesa(africa, costs));
    // SBARCO UK: the purchase of the rounds before the landing, factory by factory
    final Optional<SbarcoUk.Turno> turn = SbarcoUk.turno(data, player);
    // BOMBARDIERI SEMPRE: before the share of the west, not while a landing is prepared (switch
    // off: none)
    final Optional<ProPurchaseOrders.Mandatory> bombers =
        turn.isPresent() && !BombardieriPresto.attiva(data, player)
            ? Optional.empty()
            : BombardieriSempre.ordine(data, player, base, costs, pus);
    pus -= BombardieriSempre.spesa(bombers, costs);
    if (turn.isPresent()) {
      final Optional<CoperturaUk.Stato> cover = CoperturaUk.stato(data, player);
      final int near =
          cover
              .map(CoperturaUk.Stato::trasporti)
              .orElseGet(() -> SpiaggiaComune.vicini(data, player));
      final SbarcoUk.Spesa s =
          SbarcoUk.spesa(
              pus, near, cover.map(CoperturaUk.Stato::navi).orElse(0), turn.get(), costs);
      final List<ProPurchaseOrders.Mandatory> all = new ArrayList<>(africa);
      bombers.ifPresent(all::add);
      final List<ProPurchaseOrders.Mandatory> west =
          SbarcoUk.ordini(turn.get(), s, cover.map(CoperturaUk.Stato::cantiere).orElse(null));
      // TRASPORTI AL SICURO: never at home where no port holds (switch off: as ordered)
      final Optional<String> safe = SbarcoUk.portoSicuro(data, player);
      final int troopCost =
          Math.max(
              1,
              turn.get().truppe().stream()
                  .mapToInt(x -> costs.getOrDefault(x, 0))
                  .filter(x -> x > 0)
                  .min()
                  .orElse(1));
      final int most = pus / troopCost;
      final boolean escort = safe.filter(p -> SbarcoUk.scortaLontana(data, player, p)).isPresent();
      all.addAll(
          safe.map(p -> SbarcoUk.soloAlSicuro(west, turn.get(), p, most, escort)).orElse(west));
      base.ifPresent(
          b ->
              b.mandatory().stream()
                  .filter(
                      m -> bombers.isEmpty() || !m.unitTypes().equals(bombers.get().unitTypes()))
                  .forEach(all::add));
      final JsonObject r = new JsonObject();
      r.addProperty("pu", pus);
      r.addProperty("quota_pct", turn.get().quota());
      r.addProperty("trasporti_in_tempo", near);
      r.addProperty("truppe_londra", s.truppe());
      r.addProperty("trasporti_ordinati", s.trasporti());
      r.addProperty("navi_ordinate", s.navi());
      turn.get().altrove().forEach((f, n) -> r.addProperty("fanti_" + f, n));
      cover.ifPresent(x -> r.add("copertura", x.riga().deepCopy()));
      safe.ifPresent(
          p -> {
            r.addProperty("trasporti_solo_in", p);
            r.addProperty("scorta_lontana", escort);
          });
      synchronized (PENDENTI) {
        PENDENTI.put(player.getName(), r);
      }
      return new ProPurchaseOrders(
          base.map(b -> "sbarco_uk + " + b.label()).orElse("sbarco_uk"),
          base.map(ProPurchaseOrders::mix).orElse(List.of()),
          List.copyOf(all),
          c.piazzamento(),
          base.map(ProPurchaseOrders::stagingTerritories).orElse(List.of()),
          Math.max(turn.get().quota(), base.map(ProPurchaseOrders::minimumShare).orElse(0.0)));
    }
    // SPIAGGIA COMUNE: more until the force for the joint landing is ready
    final double quota = SpiaggiaComune.quotaInglese(data, player, c.quota());
    // AEREI SULLA SPIAGGIA: and the fighters that will land on the beach
    final Territory home = data.getMap().getTerritoryOrNull(c.casa().get(0));
    final int fighterCost = costs.getOrDefault("fighter", 0);
    final int west = (int) Math.floor(pus * quota / 100);
    final int fighters =
        home != null
                && AereiSpiaggia.compra(data, player)
                && SpiaggiaComune.preparaInglesi(data, player)
            ? AereiSpiaggia.daComprare(
                AereiSpiaggia.vicini(data, player, home),
                west,
                fighterCost,
                AereiSpiaggia.Config.get())
            : 0;
    final int share = west - fighters * fighterCost;
    final int waiting =
        Math.max(
            0,
            ForzaStabile.truppeInCosta(data, player, c.casa(), c.distanzaCasa()) - c.guarnigione());
    // SPIAGGIA COMUNE: with those on their way home, or it would buy ships and no troops
    final int ships =
        Math.max(
            ForzaStabile.trasportiVicini(data, player, c.casa()),
            SpiaggiaComune.inArrivo(data, player));
    final ForzaStabile.Coppie pairs =
        ForzaStabile.coppie(
            share,
            waiting,
            ships * c.truppePerTrasporto(),
            c.truppePerTrasporto(),
            costs.getOrDefault("transport", 0),
            c.truppe().stream().map(t -> costs.getOrDefault(t, 0)).toList());
    // SBARCO UK: first the troops in the factory of the beach (switch off: nothing)
    final List<ProPurchaseOrders.Mandatory> mandatory = new ArrayList<>(africa);
    bombers.ifPresent(mandatory::add);
    mandatory.addAll(SbarcoUk.allaSpiaggia(data, player));
    if (fighters > 0) {
      mandatory.add(
          new ProPurchaseOrders.Mandatory(
              "aerei_spiaggia", List.of("fighter"), fighters, c.casa().get(0)));
    }
    if (pairs.truppe() > 0) {
      mandatory.add(
          new ProPurchaseOrders.Mandatory(
              "truppe_londra", c.truppe(), pairs.truppe(), c.casa().get(0)));
    }
    if (pairs.trasporti() > 0) {
      mandatory.add(
          new ProPurchaseOrders.Mandatory(
              "trasporti_ovest", List.of("transport"), pairs.trasporti()));
    }
    base.ifPresent(
        b ->
            b.mandatory().stream()
                .filter(m -> bombers.isEmpty() || !m.unitTypes().equals(bombers.get().unitTypes()))
                .forEach(mandatory::add));
    final JsonObject row = new JsonObject();
    row.addProperty("pu", pus);
    row.addProperty("pu_ovest", west);
    row.addProperty("quota_pct", quota);
    row.addProperty("caccia_ordinati", fighters);
    row.addProperty("truppe_in_attesa", waiting);
    row.addProperty("trasporti_in_tempo", ships);
    row.addProperty("truppe_londra", pairs.truppe());
    row.addProperty("trasporti_ordinati", pairs.trasporti());
    synchronized (PENDENTI) {
      PENDENTI.put(player.getName(), row);
    }
    return new ProPurchaseOrders(
        base.map(b -> "quota_ovest_uk + " + b.label()).orElse("quota_ovest_uk"),
        base.map(ProPurchaseOrders::mix).orElse(List.of()),
        List.copyOf(mandatory),
        c.piazzamento(),
        base.map(ProPurchaseOrders::stagingTerritories).orElse(List.of()),
        Math.max(quota, base.map(ProPurchaseOrders::minimumShare).orElse(0.0)));
  }

  /** Writes the turn's purchase row on the real game. */
  static void scriviAcquisto(final GameState data, final GamePlayer player) {
    final JsonObject row;
    synchronized (PENDENTI) {
      row = PENDENTI.remove(player.getName());
    }
    if (row != null) {
      IndicazioniP6.registra(
          data,
          player,
          TIPO,
          "QUOTA_OVEST_ACQUISTI",
          "meta' dei PU in truppe a Londra e nei trasporti per portarle",
          row);
    }
  }
}
