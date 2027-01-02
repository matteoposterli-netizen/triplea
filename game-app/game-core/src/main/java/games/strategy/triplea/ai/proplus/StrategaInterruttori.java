package games.strategy.triplea.ai.proplus;

import games.strategy.engine.data.properties.GameProperties;
import java.io.Serializable;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Switches of the "Pro+ Stratega LLM" per alliance (steps R0 and R2a), each with its default. Game
 * properties {@code "Pro+ stratega llm spento: <alliance>"} (ids turned off) and {@code "Pro+
 * stratega llm acceso: <alliance>"} (ids turned on), comma separated; set by the autoplay ({@code
 * --stratega-spento}, {@code --stratega-acceso}), no panel.
 *
 * <ul>
 *   <li>{@link #LISTE} (default on) off: the LLM's irreplaceable/expendable lists are not applied
 *       to Hard's defense (the LLM is still called and still answers them);
 *   <li>{@link #TENUTE} (default OFF from step R2a, measured in R0: holds cost the Axis ~1.5 VC):
 *       off = no hold/reinforcement candidate and no hold/reinforcement outside the list. The hold
 *       AFTER a conquest is not concerned;
 *   <li>{@link #OMBRA} (default on) off: no shadow campaign planner ({@link CampagnaOmbra}, never
 *       an effect on the game anyway);
 *   <li>{@link #IMPEGNO} (step R2b, default from {@code impegno.acceso_di_default} of the data
 *       file: OFF) on: the first campaign that acts ({@link Impegno});
 *   <li>{@link #ASSEDIO} and {@link #ALLEATI_R4} (step R4, defaults from {@code impegno.r4}: OFF),
 *       on top of {@link #IMPEGNO}: the Axis' siege and Africa ({@link Assedio}), the Allies'
 *       Gibraltar hub and Africa ({@link SnodoAlleati});
 *   <li>{@link #ALLEATI_R5} (step R5, default from {@code impegno.r5}: OFF), on top of {@link
 *       #IMPEGNO}: the Allies remade ({@link AlleatiR5}); for the USA and the United Kingdom it
 *       replaces R3a and {@link #ALLEATI_R4}.
 *   <li>{@link #SQUADRA_GIBILTERRA} (step R6, default from {@code impegno.r6}: OFF), on top of
 *       {@link #IMPEGNO}: the USA's Gibraltar squadron ({@link SquadraGibilterra}); only the USA
 *       play the commitment, the other Allies play as Hard.
 *   <li>{@link #ITALIA_CONVOGLIO} (step R6c, default from {@code impegno.r6c}: OFF), on top of
 *       {@link #ASSEDIO}: Italy's Africa shuttle in convoy ({@link ConvoglioItalia}).
 *   <li>{@link #COMPITI} (step P1, default from {@code compiti.json}: OFF), on top of {@link
 *       #IMPEGNO}: the generic task mechanism ({@link Compiti}); it replaces the commitment of the
 *       alliance: the nations with a task play it, the others play as Hard.
 *   <li>{@link #REGNO_UNITO_P3} (step P3, default from {@code compiti.json} {@code p3}: OFF), on
 *       top of {@link #COMPITI}: the city to hold and the bridgehead weight ({@link CittaPonte}).
 *   <li>{@link #USA_PRONTI}, {@link #NORVEGIA_PRESTO}, {@link #RUSSIA_FRONTE} (step P4, defaults
 *       from {@code p4.json}: OFF), independent of {@link #COMPITI} and {@link #IMPEGNO}: three
 *       indications to Hard ({@link IndicazioniP4}).
 *   <li>{@link #USA_PROPORZIONE}, {@link #NORVEGIA_SCORTA} (step P5, defaults from {@code p5.json}:
 *       OFF): the USA's landing force in proportion in the neutral rounds ({@link ForzaSbarco}) and
 *       the escorted landing of the UK ({@link ScortaSbarco}, with {@link #NORVEGIA_PRESTO}).
 *   <li>{@link #SBARCO_CONCENTRATO}, {@link #NORVEGIA_ESPOSTA} (step P6, defaults from {@code
 *       p6.json}: OFF): the loaded US transports land together on Axis land ({@link
 *       SbarcoConcentrato}); the UK lands on its weighted target also with exposed transports
 *       ({@link ScortaSbarco}, with {@link #NORVEGIA_PRESTO}).
 *   <li>{@link #NIENTE_NEUTRALI}, {@link #PONTE_UK}, {@link #PONTE_PRONTI} (step P7, defaults from
 *       {@code p7.json}: OFF): no war on the true neutrals and no attack on their land; the UK's
 *       weight on the US bridgehead of the round; the UK's land purchase at home ({@link
 *       IndicazioniP7}).
 *   <li>{@link #PONTE_CONCENTRATO} (step P9+P10, default from {@code p9.json}: OFF): the UK's
 *       reinforcement on ONE bridgehead of the round, with all the cargo ({@link
 *       PonteConcentrato}); it replaces {@link #PONTE_UK} while on.
 *   <li>{@link #ITALIA_EST}, {@link #ITALIA_AFRICA}, {@link #CAPITALE_MINIMA}, {@link
 *       #ITALIA_GIBILTERRA} (step P12, defaults from {@code p12.json}: OFF), on top of the
 *       commitment and the siege: Italy's four levers ({@link LeveItalia}).
 *   <li>{@link #TARANTO}, {@link #FABBRICHE_TENUTE}, {@link #BOMBARDAMENTO_MOSCA} (step P13,
 *       defaults from {@code p13.json}: OFF): the UK's raid on the Italian fleet at round 1, the
 *       captured Russian factories held, the bombing of Moscow ({@link LeveP13}).
 *   <li>{@link #AEREI_CORRETTI} (step P14, default OFF, per alliance): the air base's bonus and the
 *       carrier landings in the range of the air units of the own attacks ({@link AereiCorretti}).
 *   <li>{@link #USA_CARICO}, {@link #CAPITALE_OLTRANZA}, {@link #PONTE_ALLEATO} (step PV1, defaults
 *       from {@code pv1.json}: OFF): land units for the empty US transports at the port, the
 *       Russian capital held to the end, British troops in America on US transports ({@link
 *       LevePv1}).
 *   <li>{@link #UCRAINA_CONTRATTACCO}, {@link #UCRAINA_PRESIDIO} (step P15, defaults from {@code
 *       p15.json}: OFF): Russia's extra attacks on Ukraine and its neighbours, Ukraine reinforced
 *       only when it holds ({@link LeveP15}).
 *   <li>{@link #GERMANIA_VELOCE}, {@link #GUERRA_RUSSIA_R3} (step P16, defaults from {@code
 *       p16.json}: OFF): a share of Germany's land purchase in fast units, no German war on Russia
 *       before round 3 ({@link LeveP16}).
 *   <li>{@link #NON_COMBATTENTI_AL_SICURO} (fix of 12/12, default ON, also with Pro+ nudo): the AA
 *       guns and every land unit with defense 0 never stay alone where an enemy land attack can
 *       reach them ({@link games.strategy.triplea.ai.pro.ProNonCombatantGuard}).
 *   <li>{@link #BOMBARDAMENTO_GERMANIA}, {@link #LENINGRADO_FORTEZZA} (step ALLEATI FORTI, defaults
 *       from {@code alleati-forti.json}: OFF, on with the box "Alleati forti"): the USA and the UK
 *       bomb Germany's factories every round; Russia stacks at Novgorod and counterattacks the
 *       isolated stacks ({@link LeveAlleatiForti}).
 *   <li>{@link #RETE_SBARCHI} (step RETE DI SBARCHI, default from {@code rete-sbarchi.json}: OFF,
 *       in no box): with sbarco_concentrato, the USA land on the important targets only when take
 *       and hold are safe and build the network of landings before ({@link ReteSbarchi}).
 *   <li>{@link #CATENA_SBARCHI}, {@link #CATENA_NODI_33} (step CATENA DI SBARCHI, default from
 *       {@code catena-sbarchi.json}: OFF; catena_nodi33 = nodes held at 33%).
 *   <li>{@link #SBARCHI_ESPOSTI} (step SBARCHI ESPOSTI, 18/12: OFF, in no box): with the network, a
 *       landing that holds is made even if its transports stay exposed ({@link ReteSbarchi}).
 *   <li>{@link #PRESIDIO_ALLEATO}, {@link #PRESIDIO_OMBRA} (step PRESIDIO ALLEATO, 20/12: OFF, in
 *       no box): the free US/UK troops on board land on a threatened allied base of value if it
 *       then holds; the shadow computes and writes only ({@link PresidioAlleato}).
 *   <li>{@link #RETE_PESATA}, {@link #MINACCIA_OVEST} (step PRESSIONE A OVEST, 20/12: OFF, in no
 *       box): weighted key targets and decaying distance in the network value; the shuttle of the
 *       idle troops at the ports and no new US transports while many wait empty ({@link
 *       PressioneOvest}).
 *   <li>{@link #ORCHESTRATORE_OVEST} (step ORCHESTRATORE OVEST, 21/12: OFF, in no box): the phase
 *       of the USA on the western front every round, pressure or landing ({@link FronteOvest}).
 *   <li>{@link #SPOLA} (step SPOLA, 21/12: OFF; 22/12 in the Allies box): the empty transports of
 *       the USA, the UK and Italy go back toward the nearest port whose free troops fill them,
 *       stopping only in safe zones ({@link Spola}).
 *   <li>{@link #SCRAMBLE_DIFESA} (step SCRAMBLE, 22/12: OFF; 23/12 in the Allies box): every Pro+
 *       safety check of a sea zone ({@link ForzaSbarco#vittoria}: spola, landings, gathering,
 *       bridgeheads) also counts the allied planes that can scramble to it (the British fighters of
 *       London for 109/110).
 *   <li>{@link #FRONTE_COMUNE} (step FRONTE COMUNE, 22/12: OFF, in no box): the US purchase (10
 *       transports, 7 planes, land pairs), half of the UK purchase to the western front (escort
 *       ships at London or in Canada, troops at London) and the British ships covering the loaded
 *       US convoys ({@link FronteComune}).
 *   <li>{@link #TETTO_TRASPORTI_USA}, {@link #PRECEDENZA_USA_PONTE} (23/12: OFF, in no box): Hard
 *       buys no US transport above the cap; the British bridge leaves the US transports that the US
 *       troops on the same sea zone fill ({@link TrasportiUsa}).
 *   <li>{@link #TETTO_TRUPPE_USA} (23/12: OFF, in no box): Hard buys a new US transport only for
 *       the troops left on the coast once the returning transports are filled, troops otherwise.
 *   <li>{@link #FORZA_STABILE_USA} (23/12: OFF; 24/12 in the Allies box): the USA keep a fixed air
 *       and naval force that sails with the transports, replace its losses only and spend the rest
 *       in troops and transports; landings only when the escort covers them ({@link ForzaStabile}).
 *   <li>{@link #FANTERIA_CARRI_USA} (24/12, Matteo: in the Allies box): with the stable force the
 *       USA buy only infantry and armour as troops, no artillery ({@link ForzaStabile});
 *   <li>{@link #TRASPORTI_RITORNO_USA} (24/12, Matteo: in the Allies box): with the stable force
 *       the purchase counts the returning empty transport on its way home, in the turn it arrives;
 *   <li>{@link #PORTO_SICURO_USA} (24/12, Matteo: in the Allies box): with the stable force,
 *       warships guard the home port against the enemy ships near it ({@link ForzaStabile});
 *   <li>{@link #AVANZATA_MASSA} (24/12: OFF, in the Allies box): the landed force moves on all
 *       together where it wins and then holds ({@link AvanzataMassa}).
 *   <li>{@link #SBARCO_PRESTO} (25/12: OFF, in the Allies box): the loaded force gathers in a zone
 *       it reaches this turn with its escort, and after the wait does not land far from the
 *       important targets ({@link SbarcoPresto}).
 *   <li>{@link #SPIAGGIA_R5}, {@link #SPIAGGIA_R6} (25/12: OFF, in no box): USA and UK land in the
 *       same round, 5 or 6; before it they get ready ({@link SpiaggiaComune});
 *   <li>{@link #AEREI_SPIAGGIA} (25/12: OFF, in no box): British and French planes land on the
 *       beachheads and the USA count them ({@link AereiSpiaggia}).
 *   <li>{@link #SBARCO_UK_R4} (25/12: OFF, in no box): the UK lands alone in round 4 where the
 *       beach holds, the USA wait one turn away and reinforce it in the next round ({@link
 *       SbarcoUk}).
 *   <li>{@link #FRONTE_RUSSO_USA} (25/12: OFF, in no box): the first landing of the USA goes where
 *       the eastern ally's cities are reached on foot ({@link FronteRusso});
 *   <li>{@link #EGITTO_UK} (25/12: OFF, in no box): the UK gathers in its African base, builds a
 *       factory there in the first turn and infantry until it is safe ({@link EgittoUk}).
 *   <li>{@link #TIENI_TESTA} (24/12: OFF, in the Allies box): USA and UK hold and feed the
 *       bridgeheads they took ({@link TieniTesta}).
 *   <li>{@link #SBARCO_COMUNE} (24/12: OFF, in the Allies box): the UK keeps troops and ships for
 *       the USA's landing of the round ({@link SbarcoComune}).
 *   <li>{@link #QUOTA_OVEST_UK} (24/12: OFF, in the Allies box): half of the UK's PUs in troops at
 *       London and the transports they need, the rest as before ({@link QuotaOvestUk}).
 *   <li>{@link #RINFORZO_A_TERRA} (step RINFORZO A TERRA, 22/12: OFF, in no box): the loaded US
 *       transports left on board unload on an allied bridgehead next to the targets if it holds and
 *       the unload zone is safe; the advance by land is Hard's ({@link RinforzoATerra}).
 *   <li>{@link #RIPARAZIONI_MISURATE}, {@link #CACCIA_INTERCETTORI} (step DIFESA AEREA, defaults
 *       from {@code difesa-aerea.json}: OFF, per alliance, Axis and Allies): only the repair the
 *       placement needs; fighters that intercept the raids and stay at the bombed factories ({@link
 *       DifesaAerea}).
 * </ul>
 */
public enum StrategaInterruttori {
  LISTE("liste", true),
  TENUTE("tenute", false),
  OMBRA("ombra", true),
  IMPEGNO("impegno", false),
  ASSEDIO("assedio", false),
  ALLEATI_R4("alleati_r4", false),
  ALLEATI_R5("alleati_r5", false),
  SQUADRA_GIBILTERRA("squadra_gibilterra", false),
  ITALIA_CONVOGLIO("italia_convoglio", false),
  COMPITI("compiti", false),
  REGNO_UNITO_P3("regno_unito_p3", false),
  USA_PRONTI("usa_pronti", false),
  NORVEGIA_PRESTO("norvegia_presto", false),
  RUSSIA_FRONTE("russia_fronte", false),
  USA_PROPORZIONE("usa_proporzione", false),
  NORVEGIA_SCORTA("norvegia_scorta", false),
  SBARCO_CONCENTRATO("sbarco_concentrato", false),
  NORVEGIA_ESPOSTA("norvegia_esposta", false),
  NIENTE_NEUTRALI("niente_neutrali", false),
  PONTE_UK("ponte_uk", false),
  PONTE_PRONTI("ponte_pronti", false),
  PONTE_CONCENTRATO("ponte_concentrato", false),
  ITALIA_EST("italia_est", false),
  ITALIA_AFRICA("italia_africa", false),
  CAPITALE_MINIMA("capitale_minima", false),
  ITALIA_GIBILTERRA("italia_gibilterra", false),
  TARANTO("taranto", false),
  FABBRICHE_TENUTE("fabbriche_tenute", false),
  BOMBARDAMENTO_MOSCA("bombardamento_mosca", false),
  AEREI_CORRETTI("aerei_corretti", false),
  USA_CARICO("usa_carico", false),
  CAPITALE_OLTRANZA("capitale_oltranza", false),
  PONTE_ALLEATO("ponte_alleato", false),
  UCRAINA_CONTRATTACCO("ucraina_contrattacco", false),
  UCRAINA_PRESIDIO("ucraina_presidio", false),
  GERMANIA_VELOCE("germania_veloce", false),
  GUERRA_RUSSIA_R3("guerra_russia_r3", false),
  NON_COMBATTENTI_AL_SICURO("non_combattenti_al_sicuro", true),
  BOMBARDAMENTO_GERMANIA("bombardamento_germania", false),
  LENINGRADO_FORTEZZA("leningrado_fortezza", false),
  RETE_SBARCHI("rete_sbarchi", false),
  RIPARAZIONI_MISURATE("riparazioni_misurate", false),
  CACCIA_INTERCETTORI("caccia_intercettori", false),
  CATENA_SBARCHI("catena_sbarchi", false),
  CATENA_NODI_33("catena_nodi33", false),
  SBARCHI_ESPOSTI("sbarchi_esposti", false),
  PRESIDIO_ALLEATO("presidio_alleato", false),
  PRESIDIO_OMBRA("presidio_ombra", false),
  RETE_PESATA("rete_pesata", false),
  MINACCIA_OVEST("minaccia_ovest", false),
  ORCHESTRATORE_OVEST("orchestratore_ovest", false),
  SPOLA("spola", false),
  RINFORZO_A_TERRA("rinforzo_a_terra", false),
  SCRAMBLE_DIFESA("scramble_difesa", false),
  FRONTE_COMUNE("fronte_comune", false),
  TETTO_TRASPORTI_USA("tetto_trasporti_usa", false),
  PRECEDENZA_USA_PONTE("precedenza_usa_ponte", false),
  TETTO_TRUPPE_USA("tetto_truppe_usa", false),
  FORZA_STABILE_USA("forza_stabile_usa", false),
  QUOTA_OVEST_UK("quota_ovest_uk", false),
  SBARCO_COMUNE("sbarco_comune", false),
  TIENI_TESTA("tieni_testa", false),
  FANTERIA_CARRI_USA("fanteria_carri_usa", false),
  TRASPORTI_RITORNO_USA("trasporti_ritorno_usa", false),
  PORTO_SICURO_USA("porto_sicuro_usa", false),
  AVANZATA_MASSA("avanzata_massa", false),
  SBARCO_PRESTO("sbarco_presto", false),
  SPIAGGIA_R5("spiaggia_r5", false),
  SPIAGGIA_R6("spiaggia_r6", false),
  AEREI_SPIAGGIA("aerei_spiaggia", false),
  SBARCO_UK_R4("sbarco_uk_r4", false),
  /** 25/12 (Matteo): USA and UK on the same beach in round 5 ({@link SbarcoInsieme}); off. */
  SBARCO_INSIEME_R5("sbarco_insieme_r5", false),
  /**
   * 26/12 (Matteo): the US escort follows the threat ({@link ScortaMinaccia}); in the Allies box.
   */
  SCORTA_MINACCIA_USA("scorta_minaccia_usa", false),
  /** 26/12 (Matteo): the bombers are bought again ({@link BombardieriSempre}); off. */
  BOMBARDIERI_SEMPRE("bombardieri_sempre", false),
  /** 26/12 (Matteo): the troops reinforce ({@link RinforzaTeste}); in the Allies box, 27/12. */
  RINFORZA_TESTE("rinforza_teste", false),
  /** 26/12 (Matteo): bombers early, raids from round 4 ({@link BombardieriPresto}); off. */
  BOMBARDIERI_PRESTO("bombardieri_presto", false),
  /** 26/12 (Matteo): troops given up to close the road to the capital ({@link ChiudiStrada}). */
  CHIUDI_STRADA("chiudi_strada", false),
  /** 26/12 (Matteo): the northern troops go back toward the capital ({@link RientroNord}); off. */
  RIENTRO_NORD("rientro_nord", false),
  FRONTE_RUSSO_USA("fronte_russo_usa", false),
  EGITTO_UK("egitto_uk", false),
  /** 26/12 (Matteo): the base buys only on a threat before the landing ({@link EgittoUk}); off. */
  EGITTO_LEGGERO("egitto_leggero", false),
  /**
   * 27/12 (Matteo): no transports at home in a port that does not hold ({@link SbarcoUk}); Allies
   * box.
   */
  TRASPORTI_AL_SICURO("trasporti_al_sicuro", false),
  /**
   * 29/12: Hard's transports never load the garrisons {@code tieni_testa} keeps in place ({@code
   * ProTuning.unloadableHeldUnits}, {@code amphibiousHeldUnits}); Allies box.
   */
  GUARNIGIONI_FERME("guarnigioni_ferme", false),
  /**
   * 29/12: the mass advance only where the enemy's retake is not almost sure, counting only the
   * British that will follow, booked for it ({@link AvanzataMassa}); Allies box.
   */
  AVANZATA_PRUDENTE("avanzata_prudente", false),
  /**
   * 29/12: the mass advance leaves behind the guard that keeps the place it starts from, unless the
   * target is worth much more ({@link PartenzaDifesa}); in the Allies box.
   */
  PARTENZA_DIFESA("partenza_difesa", false),
  /**
   * 29/12 (Matteo): the free warships cover the British transports that unloaded ({@link
   * ScortaScarico}); in the Allies box.
   */
  SCORTA_SCARICO("scorta_scarico", false),
  /**
   * 2/1 (Matteo): the American warships cover the American transports left alone, empty ones too
   * ({@link ScortaScarico}); in no box.
   */
  SCORTA_SCARICO_USA("scorta_scarico_usa", false),
  /**
   * 30/12: no hopeless attack and no small detachment out of the place where the US or British
   * force gathers ({@link AttacchiConcentrati}); in the Allies box.
   */
  ATTACCHI_CONCENTRATI("attacchi_concentrati", false),
  /**
   * 31/12 (Matteo): the force the USA buy above the minimum never costs more than what is at sea
   * and each enemy unit asks for it once ({@link ScortaMinaccia}); in the Allies box since 1/1.
   */
  SCORTA_PROPORZIONATA("scorta_proporzionata", false),
  /**
   * 31/12 (Matteo): the USA buy ships only for the troops that exist or are bought this turn, not
   * for those of the next turns ({@link ForzaStabile}); in the Allies box since 1/1.
   */
  NAVI_PER_TRUPPE("navi_per_truppe", false),
  /** 31/12 (Matteo): the USA defend their home first ({@link CasaUsa}); in no box. */
  DIFESA_CASA_USA("difesa_casa_usa", false),
  /**
   * 31/12 (Matteo): the British warships cover the loaded and the own transports before the empty
   * American ones ({@link SbarcoComune}, {@link ScortaScarico}); in no box.
   */
  SCORTA_CARICHI("scorta_carichi", false),
  /**
   * 31/12 (Matteo): the shuttle counts the warships bought this turn for the home port ({@link
   * Spola}); in the Allies box since 1/1.
   */
  SPOLA_NAVI_COMPRATE("spola_navi_comprate", false),
  /** 31/12 (Matteo): the army of Leningrad does not go into Karelia ({@link Leningrado}). */
  LENINGRADO("leningrado_non_in_carelia", false),
  /**
   * 27/12 (Matteo): the fighters go where they can escort ({@link ScortaBombardieri}); Allies box.
   */
  SCORTA_BOMBARDIERI("scorta_bombardieri", false);

  public static final String KEY = "Pro+ stratega llm spento: ";
  public static final String KEY_ACCESI = "Pro+ stratega llm acceso: ";

  private final String id;
  private final boolean predefinito;

  StrategaInterruttori(final String id, final boolean predefinito) {
    this.id = id;
    this.predefinito = predefinito;
  }

  public String id() {
    return id;
  }

  /** The default of the switch (no property). */
  public boolean predefinito() {
    if (this == IMPEGNO) {
      return Impegno.Config.get().accesoDiDefault();
    }
    if (this == ASSEDIO) {
      return ConfigR4.get().assedioDiDefault();
    }
    if (this == ALLEATI_R4) {
      return ConfigR4.get().alleatiDiDefault();
    }
    if (this == ALLEATI_R5) {
      return AlleatiR5.Config.get().accesoDiDefault();
    }
    if (this == SQUADRA_GIBILTERRA) {
      return SquadraGibilterra.Config.get().accesoDiDefault();
    }
    if (this == ITALIA_CONVOGLIO) {
      return ConvoglioItalia.Config.get().accesoDiDefault();
    }
    if (this == COMPITI) {
      return Compito.dati().accesoDiDefault();
    }
    if (this == REGNO_UNITO_P3) {
      return CittaPonte.Config.get().accesoDiDefault();
    }
    if (this == USA_PRONTI) {
      return IndicazioniP4.Config.get().usaDiDefault();
    }
    if (this == NORVEGIA_PRESTO) {
      return IndicazioniP4.Config.get().norvegiaDiDefault();
    }
    if (this == RUSSIA_FRONTE) {
      return IndicazioniP4.Config.get().fronteDiDefault();
    }
    if (this == USA_PROPORZIONE) {
      return IndicazioniP5.Config.get().usaDiDefault();
    }
    if (this == NORVEGIA_SCORTA) {
      return IndicazioniP5.Config.get().scortaDiDefault();
    }
    if (this == SBARCO_CONCENTRATO) {
      return IndicazioniP6.Config.get().sbarcoDiDefault();
    }
    if (this == NORVEGIA_ESPOSTA) {
      return IndicazioniP6.Config.get().espostaDiDefault();
    }
    if (this == NIENTE_NEUTRALI) {
      return IndicazioniP7.Config.get().neutraliDiDefault();
    }
    if (this == PONTE_UK) {
      return IndicazioniP7.Config.get().ponteDiDefault();
    }
    if (this == PONTE_PRONTI) {
      return IndicazioniP7.Config.get().prontiDiDefault();
    }
    if (this == PONTE_CONCENTRATO) {
      return PonteConcentrato.Config.get().diDefault();
    }
    if (LeveP13.LEVE.contains(this)) {
      return LeveP13.Config.get().diDefault(this);
    }
    if (LeveP15.LEVE.contains(this)) {
      return LeveP15.Config.get().diDefault(this);
    }
    if (LeveP16.LEVE.contains(this)) {
      return LeveP16.Config.get().diDefault(this);
    }
    if (LevePv1.LEVE.contains(this)) {
      return LevePv1.Config.get().diDefault(this);
    }
    if (LeveAlleatiForti.LEVE.contains(this)) {
      return LeveAlleatiForti.Config.get().diDefault(this);
    }
    if (this == RETE_SBARCHI) {
      return ReteSbarchi.Config.get().diDefault();
    }
    if (this == PRESIDIO_ALLEATO) {
      return PresidioAlleato.Config.get().diDefault();
    }
    if (this == CATENA_SBARCHI || this == CATENA_NODI_33) {
      return CatenaSbarchi.Config.get().diDefault();
    }
    if (DifesaAerea.LEVE.contains(this)) {
      return DifesaAerea.Config.get().diDefault(this);
    }
    if (LeveItalia.LEVE.contains(this)) {
      return LeveItalia.Config.get().diDefault(this);
    }
    return predefinito;
  }

  public static Optional<StrategaInterruttori> of(final String id) {
    return Arrays.stream(values())
        .filter(s -> s.id.equals(id.strip().toLowerCase(Locale.ROOT)))
        .findFirst();
  }

  /** On for {@code alliance}: turned on, else not turned off and on by default. */
  public boolean acceso(final GameProperties props, final String alliance) {
    if (lista(props, KEY_ACCESI + alliance).contains(id)) {
      return true;
    }
    if (lista(props, KEY + alliance).contains(id)) {
      return false;
    }
    return predefinito();
  }

  /** The ids turned off for {@code alliance}. */
  public static List<String> spenti(final GameProperties props, final String alliance) {
    return lista(props, KEY + alliance);
  }

  /** The ids turned on for {@code alliance}. */
  public static List<String> accesi(final GameProperties props, final String alliance) {
    return lista(props, KEY_ACCESI + alliance);
  }

  private static List<String> lista(final GameProperties props, final String key) {
    if (props.get(key) instanceof String s && !s.isBlank()) {
      return Arrays.stream(s.split(",")).map(String::strip).filter(x -> !x.isEmpty()).toList();
    }
    return List.of();
  }

  /** Turns off the listed switches for {@code alliance} ("liste,tenute"; empty = none off). */
  public static void set(final GameProperties props, final String alliance, final String ids) {
    scrivi(props, KEY + alliance, ids);
  }

  /** Turns on the listed switches for {@code alliance} ("tenute"; empty = none forced on). */
  public static void accendi(final GameProperties props, final String alliance, final String ids) {
    scrivi(props, KEY_ACCESI + alliance, ids);
  }

  private static void scrivi(final GameProperties props, final String key, final String ids) {
    final List<String> list =
        Arrays.stream(ids.split("[,+]"))
            .map(String::strip)
            .filter(x -> !x.isEmpty())
            .map(
                x ->
                    of(x)
                        .orElseThrow(
                            () ->
                                new IllegalArgumentException(
                                    "Interruttore dello Stratega sconosciuto: "
                                        + x
                                        + " (liste, tenute, ombra, impegno, assedio, alleati_r4,"
                                        + " alleati_r5, squadra_gibilterra, italia_convoglio,"
                                        + " compiti, regno_unito_p3, usa_pronti,"
                                        + " norvegia_presto, russia_fronte, usa_proporzione,"
                                        + " norvegia_scorta, sbarco_concentrato,"
                                        + " norvegia_esposta, niente_neutrali, ponte_uk,"
                                        + " ponte_pronti, ponte_concentrato, italia_est,"
                                        + " italia_africa, capitale_minima,"
                                        + " italia_gibilterra, taranto, fabbriche_tenute,"
                                        + " bombardamento_mosca, aerei_corretti, usa_carico,"
                                        + " capitale_oltranza, ponte_alleato,"
                                        + " ucraina_contrattacco, ucraina_presidio,"
                                        + " germania_veloce, guerra_russia_r3,"
                                        + " non_combattenti_al_sicuro,"
                                        + " bombardamento_germania, leningrado_fortezza,"
                                        + " rete_sbarchi, riparazioni_misurate,"
                                        + " caccia_intercettori)"))
                        .id())
            .distinct()
            .toList();
    props.set(key, (Serializable) null);
    if (!list.isEmpty()) {
      props.set(key, String.join(",", list));
    }
  }
}
