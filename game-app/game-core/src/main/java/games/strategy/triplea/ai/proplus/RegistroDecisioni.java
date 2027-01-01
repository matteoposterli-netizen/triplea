package games.strategy.triplea.ai.proplus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.strategy.engine.data.GameState;
import games.strategy.triplea.ai.pro.logging.ProLogger;
import games.strategy.triplea.ai.proplus.diario.DiaryRecorder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Step R3a: the register of the commitment's decisions, one JSON line per decision in the game's
 * diary folder ({@value #FILE}): id, round, nation, type, the alternatives with their numbers, the
 * choice, the reason (a code from {@link #MOTIVI} and a sentence), the parameters used. A decision
 * that can be checked later gets an {@code esito} line with the same id.
 *
 * <p>The last rows of a game are also kept in memory (tests; the diary may be off).
 */
public final class RegistroDecisioni {
  private RegistroDecisioni() {}

  public static final String FILE = "impegno-decisioni.jsonl";

  /** The decision types of step R3a. */
  public static final Set<String> TIPI =
      Set.of(
          "teatro",
          "bersaglio_sbarco",
          "via_libera_o_attesa",
          "sbarco",
          "rinforzo_testa_di_ponte",
          "cambio_base",
          "acquisto_programma",
          "tetto_trasporti",
          "spola",
          "campagna_africa",
          "campagna_testa_di_ponte",
          "unita_trattenute",
          // step R4
          "obiettivo_assedio",
          "rinforzo_fabbrica",
          "bombardamento",
          "italia_africa",
          "gibilterra_asse",
          "snodo_usa",
          "africa_sudafrica",
          "neutrali_est",
          "sbarramento_sud",
          // step R5
          "rotta_usa",
          "battaglia_gibilterra",
          "presa_gibilterra",
          "logoramento_uk",
          "trasporti_mare_difeso",
          "perdite_in_mare",
          // step R6
          "squadra_costruzione",
          "squadra_partenza",
          "squadra_arrivo",
          "acquisto_pressione",
          // step R6b
          "trasporti_sicurezza",
          "scorta_ondata",
          "rientro_trasporti",
          "attacco_subito",
          // step R6c
          "italia_convoglio",
          // step P1
          "compito_stato",
          "compito_acquisto",
          "compito_direzione",
          "compito_risultato",
          "compito_battaglia",
          // step P2
          "alleanza_direzione",
          "alleanza_risultato_condiviso",
          "compito_tenuta",
          "compito_a_bordo",
          // step P3
          "ponte_peso",
          "cairo_tenuta",
          // step P4
          "usa_pronti",
          "norvegia_presto",
          "russia_fronte",
          // step P5
          "usa_proporzione",
          "norvegia_scorta",
          // step P6
          "sbarco_concentrato",
          "rete_sbarchi",
          "norvegia_esposta",
          // step P7
          "niente_neutrali",
          "chiudi_strada",
          "rientro_nord",
          "ponte_uk",
          "ponte_pronti",
          // step P9+P10
          "ponte_concentrato",
          // step P12
          "p12_bilancio",
          "p12_turno",
          "p12_assalto",
          "p12_germania",
          // step P13
          "p13_taranto",
          "p13_fabbriche",
          "p13_bombardamento",
          // step P14
          "p14_aerei",
          // step PV1
          "pv1_usa_carico",
          "pv1_capitale",
          "pv1_ponte_alleato",
          // step P15
          "p15_contrattacco",
          "p15_presidio",
          "p15_ucraina",
          // step P16
          "p16_veloce",
          "p16_guerra",
          // step PF1
          "tracciamento",
          // step ALLEATI FORTI
          "forti_bombardamento",
          "forti_fortezza",
          "forti_contrattacco",
          // step DIFESA AEREA
          "difesa_riparazioni",
          "difesa_caccia",
          "difesa_decollo",
          "catena_sbarchi",
          // step PRESIDIO ALLEATO
          "presidio_alleato",
          // step PRESSIONE A OVEST
          "minaccia_ovest",
          // step ORCHESTRATORE OVEST
          "fronte_ovest",
          // step SPOLA
          "spola_trasporti",
          // step RINFORZO A TERRA
          "rinforzo_a_terra",
          // step FRONTE COMUNE
          "fronte_comune",
          "forza_stabile",
          "quota_ovest_uk",
          "sbarco_comune",
          "tieni_testa",
          "spiaggia_comune",
          "sbarco_uk",
          "fronte_russo",
          "egitto_uk",
          "aerei_spiaggia",
          "scorta_scarico",
          "attacchi_concentrati",
          "difesa_casa_usa",
          "leningrado",
          "avanzata_massa");

  /** The closed list of reason codes. */
  public static final Set<String> MOTIVI =
      Set.of(
          // step PF1
          "PF1_TURNO",
          // step DIFESA AEREA
          "RIPARAZIONI_MISURATE",
          "CACCIA_ACQUISTO",
          "CACCIA_POSIZIONE",
          "CACCIA_DECOLLO",
          "CACCIA_A_TERRA",
          // step ALLEATI FORTI
          "FORTI_BOMB_ACQUISTO",
          "FORTI_BOMB_NO",
          "FORTI_BOMB_ESITO",
          "FORTI_BOMB_TURNO",
          "FORTI_BOMB_BASE",
          "FORTI_BOMB_SCORTA",
          "FORTI_FORTEZZA_RACCOLTA",
          "FORTI_FORTEZZA_PIAZZATE",
          "FORTI_FORTEZZA_RITIRATA",
          "FORTI_CONTR_RINUNCIA",
          "FORTI_CONTR_ESEGUITO",
          // step P13
          "P13_TARANTO",
          "P13_TARANTO_NO",
          "P13_FABBRICA",
          "P13_BOMBARDAMENTO",
          "P13_BOMBARDAMENTO_NO",
          "P13_BOMBARDAMENTO_ESITO",
          "P13_BOMBARDIERE_ACQUISTO",
          // step P14
          "P14_AEREI",
          "P14_ATTERRAGGIO",
          // step PV1
          "PV1_CARICO_COMPRATO",
          "PV1_CARICO_NESSUNO",
          "PV1_CARICO_FINE_TURNO",
          "PV1_CAPITALE_CADUTA",
          "PV1_CAPITALE_MINACCIATA",
          "PV1_CAPITALE_SICURA",
          "PV1_CAPITALE_NC_SICURA",
          "PV1_CAPITALE_TENUTA",
          "PV1_PONTE_NAVIGA",
          "PV1_PONTE_FERMI",
          "PV1_PONTE_REGNO_UNITO",
          // step P15
          "P15_A_HARD",
          "P15_A_RINUNCIA",
          "P15_A_ESEGUITO",
          "P15_A_ESITO",
          "STRADA_NIENTE",
          "STRADA_RINUNCIA",
          "STRADA_CHIUSA",
          "STRADA_ESITO",
          "STRADA_ERRORE",
          "RIENTRO_NIENTE",
          "RIENTRO_ESCLUSO",
          "RIENTRO_FERMO",
          "RIENTRO_SPOSTATE",
          "RIENTRO_ERRORE",
          "P15_B_SICURA",
          "P15_B_RINUNCIA",
          "P15_B_SPOSTATE",
          "P15_B_PIAZZA_RINUNCIA",
          "P15_B_PIAZZATE",
          "P15_FINE_TURNO",
          // step P16
          "P16_VELOCE",
          "P16_VELOCE_MINACCIA",
          "P16_VELOCE_SOSPESA",
          "P16_GUERRA_VIETATA",
          "P16_GUERRA_DECADUTA",
          "P13_BOMBARDIERE_BASE",
          // step P12
          "P12_BILANCIO",
          "P12_TURNO",
          "P12_ASSALTO",
          "P12_ASSALTO_NO",
          "P12_GERMANIA_ROMA",
          // step P9+P10
          "PONTE_CONC_RINFORZO",
          "PONTE_CONC_NESSUN_CANDIDATO",
          "PONTE_CONC_NESSUNO_SOTTO_SOGLIA",
          "PONTE_CONC_GIA_SICURO",
          "PONTE_CONC_ESPOSTI",
          "PONTE_CONC_RIFIUTATO",
          // step P7
          "GUERRA_NEUTRALI_ESCLUSA",
          "BERSAGLIO_NEUTRALE_ESCLUSO",
          "PONTE_RINFORZO",
          "PONTE_NON_RAGGIUNGIBILE",
          "PONTE_ESPOSTO",
          "PONTE_PESO_ATTACCO",
          "PONTE_ESITO",
          "PRONTI_INDICAZIONE",
          "PRONTI_OLTRE_CAPACITA",
          // step P6
          "SBARCO_IN_FORZA",
          "ATTESA",
          "SBARCO_DOPO_ATTESA",
          "AVVICINAMENTO",
          "RADUNO",
          "ESITO_SBARCO",
          "SEGUITO_SBARCO",
          // step RETE DI SBARCHI
          "RETE_STATO",
          "RETE_PRESA_STABILE",
          "RETE_PRESA_STALLO",
          "RETE_NODO",
          "RETE_RINVIO",
          "RETE_ATTESA",
          "RETE_CONVERGENZA",
          "RETE_ESPOSTA",
          "CATENA_SCELTA",
          "CATENA_CAMBIO",
          "CATENA_STATO",
          "CATENA_VUOTO",
          "CATENA_SPOLA",
          "CATENA_ACQUISTO",
          "CATENA_AMMASSO",
          "CATENA_PRENOTAZIONE",
          "CATENA_PRENOTAZIONE_ESITO",
          "CATENA_RINFORZO",
          "CATENA_RINFORZO_INUTILE",
          "CATENA_RINFORZO_QUADRO",
          "SBARCO_ESPOSTO",
          "ESITO_ESPOSTO",
          "PERDITE_ESPOSTO",
          // step PRESIDIO ALLEATO
          "PRESIDIO_TURNO",
          "PRESIDIO_OMBRA",
          "PRESIDIO_ESEGUITO",
          // step PRESSIONE A OVEST
          "MINACCIA_TRASPORTI_AMMESSI",
          "MINACCIA_TRASPORTI_FERMATI",
          "MINACCIA_SPOLA",
          // step ORCHESTRATORE OVEST
          "FASE_PREPARAZIONE",
          "FASE_PRESSIONE",
          "FASE_SBARCO",
          // step SPOLA
          "SPOLA_TURNO",
          // step RINFORZO A TERRA
          "RINFORZO_A_TERRA",
          "RINFORZO_A_TERRA_NESSUNO",
          // step FRONTE COMUNE
          "FRONTE_COMUNE_ACQUISTI_USA",
          "FRONTE_COMUNE_ACQUISTI_UK",
          "FRONTE_COMUNE_SCORTA",
          "FRONTE_COMUNE_SCORTA_NESSUNA",
          // SPIAGGIA COMUNE, AEREI SULLA SPIAGGIA
          "SPIAGGIA_COMUNE_ATTESA",
          "SPIAGGIA_COMUNE_PREPARA",
          "SBARCO_UK_ATTESA",
          "SBARCO_UK_ESEGUITO",
          "TRASPORTI_VIAGGIO",
          "SBARCO_UK_RADUNO",
          "SBARCO_INSIEME_SPIAGGE",
          "SBARCO_UK_RADUNO_ESPOSTO",
          "FRONTE_RUSSO_AVANZA",
          "FRONTE_RUSSO_NESSUNO_SBARCO",
          "EGITTO_RIUNIONE",
          "EGITTO_GUARNIGIONE",
          "EGITTO_FABBRICA",
          "EGITTO_NIENTE_FABBRICA",
          "EGITTO_LEGGERO",
          "AEREI_SPIAGGIA_RISERVA",
          "AEREI_SPIAGGIA_ATTERRATI",
          "AEREI_SPIAGGIA_NESSUNO",
          // TIENI TESTA
          "TIENI_TESTA_RISERVA",
          "TIENI_TESTA_ALIMENTATA",
          "TIENI_TESTA_GUARNIGIONE",
          "TIENI_TESTA_RINFORZO",
          "TIENI_TESTA_NESSUN_RINFORZO",
          // AVANZATA IN MASSA
          "AVANZATA_ATTACCO",
          "SCORTA_SCARICO",
          "SCORTA_SCARICO_NESSUNA",
          "LOGORAMENTO_FERMATO",
          // step PARTITA VERA (31/12)
          "CASA_CONTRATTACCO",
          "CASA_MINACCIATA",
          "CASA_ACQUISTO",
          "SCORTA_VUOTI_DOPO",
          "LENINGRADO_ESCLUSO",
          "LENINGRADO_RESTA",
          "LENINGRADO_RITIRATA",
          "LENINGRADO_ERRORE",
          "DISTACCO_FERMATO",
          "AVANZATA_RINUNCIA",
          "AVANZATA_ATTESA",
          "AVANZATA_SEGUE",
          "AVANZATA_NON_SEGUE",
          // SBARCO COMUNE
          "SBARCO_COMUNE_RISERVA",
          "SBARCO_COMUNE_ESEGUITO",
          "SBARCO_COMUNE_NESSUNO",
          // QUOTA OVEST UK
          "QUOTA_OVEST_ACQUISTI",
          // FORZA STABILE USA
          "FORZA_STABILE_ACQUISTI",
          "FORZA_STABILE_SCORTA",
          "FORZA_STABILE_COPERTURA",
          "FORZA_STABILE_RIPRESA",
          "FORZA_STABILE_PRIMO_SBARCO",
          // step P5
          "PIANO_NEUTRALE",
          "PIANO_PRIMO_TURNO",
          "ACQUISTATO",
          "CARICATE",
          "SCORTA_TROVATA",
          "SCORTA_MANCANTE",
          "SCORTA_MOSSA",
          "PERDITE_SCORTA",
          // step P4
          "ACQUISTO_NEUTRALE",
          "PRIMO_TURNO_DI_GUERRA",
          "ACQUISTO_VALORE_MARE",
          "PESO_ATTIVO",
          "FRONTE",
          // step P3
          "PERSO",
          "NESSUNA_TESTA",
          "PESO_SEGUITO",
          "PESO_IGNORATO",
          // step P2
          "CONGIUNTO",
          "ACCUMULO",
          "TENUTO",
          "MINACCIATO",
          "VINCOLO_NON_RISPETTATO",
          "RIPRESA",
          "SCARICATE",
          "RILASCIO",
          // step P1
          "OTTENIBILE",
          "OSTACOLI",
          "RISULTATO_RAGGIUNTO",
          "RISULTATO_MANCATO",
          "RISULTATO_PERSO",
          "DIREZIONE_SCELTA",
          "DIREZIONE_TENUTA",
          "DIREZIONE_CAMBIATA",
          "ACQUISTO_MARE",
          "ACQUISTO_TERRA",
          "ACQUISTO_CAPACITA",
          "ATTACCO_FLOTTA",
          "PERDITE",
          "MOSSE_NON_COMBATTIMENTO",
          // teatro
          "PRIMA_SCELTA",
          "UNICO_APERTO",
          "PUNTEGGIO_MAGGIORE",
          "NESSUNO_APERTO",
          "INERZIA_ROUND",
          "ONDATA_IN_MARE",
          "INVARIATO",
          // via libera, bersaglio, sbarco
          "VIA_LIBERA",
          "MANCA_VITTORIA",
          "MANCA_TENUTA",
          "MANCANO_VITTORIA_E_TENUTA",
          "NESSUN_CARICO",
          "NESSUN_BERSAGLIO",
          "NON_IN_GUERRA",
          "VALORE_MAGGIORE",
          "ESEGUITO",
          "NON_ESEGUITO",
          // Regno Unito
          "RINFORZO",
          "COMPLETAMENTO",
          "SOLO_UK",
          "NIENTE",
          // base
          "TESTA_DI_PONTE_TENUTA",
          "TESTA_DI_PONTE_PERSA",
          "CAMBIO_TEATRO",
          // programmi, tetto, spola, campagne, trattenute
          "CARICO_BILANCIATO",
          "TRASPORTO_FERMO_VUOTO",
          "NESSUN_FERMO_VUOTO",
          "SPOLA",
          "OBIETTIVO_SCELTO",
          "PREPARAZIONE",
          // step R4
          "FABBRICHE_PRIMA",
          "MOSCA_FABBRICHE_PRESE",
          "MOSCA_70",
          "GUADAGNO_MAGGIORE",
          "NESSUN_CANDIDATO",
          "FABBRICA_CATTURATA_VICINA",
          "NESSUNA_FABBRICA_CATTURATA",
          "BOMBARDA",
          "NON_RAGGIUNGIBILE",
          "DANNO_MASSIMO",
          "NESSUN_BOMBARDIERE",
          "COMPRA_BOMBARDIERI",
          "AFRICA_PRIMA",
          "EST_EGITTO",
          "SPOLA_AFRICA",
          "FLOTTA",
          "AFRICA",
          "FRANCIA",
          "MISTO",
          "GIBILTERRA",
          "REGNO_UNITO",
          "COMPRA_SUDAFRICA",
          "SUDAFRICA_CHIUSO",
          "PRESO",
          "NON_PRESO",
          "PRESIDIO",
          "NESSUNA_MINACCIA",
          // step R5
          "MARE_GIBILTERRA_OCCUPATO",
          "GIBILTERRA_ASSE",
          "BATTAGLIA",
          "SOTTO_SOGLIA",
          "ITALIA",
          "ATTESA_ACCUMULO",
          "LOGORAMENTO",
          "MARE_DIFESO",
          "MARE_NON_DIFESO",
          "CONDIZIONE_VERA",
          "CONDIZIONE_FALSA",
          "SOLO_PROGRAMMA",
          "CONTROLLO",
          // step R6 (PRESA: the code of R5's A4 was missing, the landing to take Gibraltar threw)
          "PRESA",
          "COSTRUZIONE",
          "OBIETTIVO_COMPLETO",
          "PARTENZA_COMPLETA",
          "PARTENZA_ROUND",
          "ARRIVO",
          "ATTESA_ZONA_ACCANTO",
          "SOSTEGNO",
          "SPOLA_COPPIE",
          "SPOLA_TRUPPE",
          // step R6b
          "SICURA",
          "SCORTATA",
          "ZONA_CAMBIATA",
          "RINUNCIA",
          "FERMO",
          "RIENTRO",
          "RIENTRO_PARZIALE",
          "ATTACCO");

  private static final int MAX_MEMORIA = 5000;
  private static final Map<GameState, List<JsonObject>> MEMORIA =
      Collections.synchronizedMap(new WeakHashMap<>());

  /** A new id "R<round>-<nation>-<type>-<n>" (sequence kept in the alliance's state). */
  static String nuovoId(final JsonObject st, final int round, final String nation, final String t) {
    final int n = st.has("seq") ? st.get("seq").getAsInt() + 1 : 1;
    st.addProperty("seq", n);
    return "R" + round + "-" + nation + "-" + t + "-" + n;
  }

  /** A decision row. */
  static JsonObject decisione(
      final String id,
      final int round,
      final String nation,
      final String tipo,
      final JsonArray alternative,
      final String scelta,
      final String codice,
      final String frase,
      final JsonObject parametri) {
    if (!TIPI.contains(tipo) || !MOTIVI.contains(codice)) {
      throw new IllegalArgumentException("tipo o motivo fuori elenco: " + tipo + " / " + codice);
    }
    final JsonObject o = new JsonObject();
    o.addProperty("id", id);
    o.addProperty("riga", "decisione");
    o.addProperty("round", round);
    o.addProperty("nazione", nation);
    o.addProperty("tipo", tipo);
    o.add("alternative", alternative);
    o.addProperty("scelta", scelta);
    final JsonObject m = new JsonObject();
    m.addProperty("codice", codice);
    m.addProperty("frase", frase);
    o.add("motivo", m);
    o.add("parametri", parametri);
    return o;
  }

  /** The outcome row of decision {@code id}. */
  static JsonObject esito(
      final String id,
      final int round,
      final String nation,
      final String tipo,
      final JsonObject x) {
    final JsonObject o = new JsonObject();
    o.addProperty("id", id);
    o.addProperty("riga", "esito");
    o.addProperty("round", round);
    o.addProperty("nazione", nation);
    o.addProperty("tipo", tipo);
    o.add("esito", x);
    return o;
  }

  /** Appends {@code row} to the register (diary file and memory). Never throws. */
  static void scrivi(final GameState data, final JsonObject row) {
    final List<JsonObject> rows = MEMORIA.computeIfAbsent(data, k -> new ArrayList<>());
    synchronized (rows) {
      rows.add(row);
      if (rows.size() > MAX_MEMORIA) {
        rows.remove(0);
      }
    }
    try {
      DiaryRecorder.cartella(data)
          .ifPresent(
              folder -> {
                try {
                  Files.writeString(
                      folder.resolve(FILE),
                      row + "\n",
                      StandardCharsets.UTF_8,
                      StandardOpenOption.CREATE,
                      StandardOpenOption.APPEND);
                } catch (final IOException e) {
                  ProLogger.warn("[Pro+] Registro delle decisioni non scritto: " + e);
                }
              });
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] Registro delle decisioni: " + e);
    }
  }

  /**
   * Step R6b: a row written from outside the AI (the autoplay's monitor: {@code attacco_subito}, an
   * enemy attack on US ships seen around the enemy's battle step). Never throws.
   */
  public static void scriviEsterna(
      final GameState data,
      final String id,
      final int round,
      final String nation,
      final String tipo,
      final JsonArray alternative,
      final String scelta,
      final String codice,
      final String frase) {
    try {
      scrivi(
          data,
          decisione(id, round, nation, tipo, alternative, scelta, codice, frase, new JsonObject()));
    } catch (final RuntimeException e) {
      ProLogger.warn("[Pro+] Registro, riga esterna: " + e);
    }
  }

  /** The rows of the game kept in memory (the last {@value #MAX_MEMORIA}). */
  public static List<JsonObject> righe(final GameState data) {
    final List<JsonObject> rows = MEMORIA.get(data);
    if (rows == null) {
      return List.of();
    }
    synchronized (rows) {
      return List.copyOf(rows);
    }
  }
}
