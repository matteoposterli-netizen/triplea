@AGENTS.md

Nested `AGENTS.md` files exist throughout the source tree (under `lib/`,
`game-app/`, `http-clients/`, `gradle/`, `docs/`, etc.). When working in or
beneath a directory that contains an `AGENTS.md`, read that file as well.
Guidance from a nested `AGENTS.md` applies to its directory and descendants,
and takes precedence over higher-level `AGENTS.md` files on conflict.

---

# Progetto Pro+ (fork matteoposterli-netizen/triplea)

Memoria tecnica del progetto. **Leggere all'inizio di ogni sessione, aggiornare alla fine
(sezione "Log degli step").**

Obiettivo: potenziare l'AI "Hard" (ProAi) sulla mappa *World War II Europe 1940 2nd Edition*
(repo `triplea-maps/world_war_ii_europe`, file `map/games/ww2eur40_2nd_edition.xml`) creando una
AI **separata** "Pro+". L'utente (Matteo) non scrive codice e non usa il terminale: prova il
gioco su Windows (engine ufficiale 2026-11.16.15870, Java 25.0.3) usando lo zip della release.

## Vincoli (regole del progetto)

- Mai lavorare su `main` (il "master" del fork). Si lavora **solo sul branch `proplus`**.
- La ProAi originale (`ProAi`, "Hard (AI)") e "Hard Beta" **non vanno mai alterate**. Le
  modifiche vivono in una AI separata "Pro+" (nuove classi/sottoclassi) o dietro flag spento di
  default.
- Build e test devono passare, localmente e nella Action `ProPlus Release`.
- Non toccare file non necessari. Niente refactoring del codice upstream.
- Compatibilità salvataggi: non rinominare/cancellare campi privati delle classi
  `GameDataComponent` né cambiarne i package (serializzazione Java); non cambiare le firme dei
  metodi `@RemoteActionCode`. Vale anche per le classi Pro+ che finissero in un salvataggio.
- File specifici Pro+ fuori dal codice di gioco: `proplus/`,
  `.github/workflows/proplus-release.yml`, `.github/workflows/proplus-autoplay.yml`, modulo
  `game-app/proplus-autoplay` (+ 2 righe in `settings.gradle.kts`).
- Upstream: `https://github.com/triplea-game/triplea` (branch `main`). Il fork `main` va tenuto
  identico all'upstream; `proplus` si aggiorna con merge da `main`.

## Verifica delle prove (regola di Matteo, 27/12/2026, obbligatoria)

Un KPI non basta mai. Prima di riferire una prova: (1) scrivere prima cosa deve fare la leva (round, unita', da dove a dove) e
dove NON deve cambiare nulla; (2) rivedere turno per turno 3 partite PC in cui scatta, per tutte le nazioni coinvolte;
(3) contare in tutte le partite quante volte scatta e quante fa la mossa prevista; (4) confronto round per round con la
produzione, anche dove non doveva agire; (5) rivedere 3 perse e 3 vinte; (6) un numero che contraddice la logica e' un sospetto
errore; (7) regola non rispettata = prova non valida: correggere e rifare da soli; (8) il report comincia con
"La regola ha funzionato come previsto: si / no / in parte".

## Moduli rilevanti

Nomi Gradle piatti (`:game-core`, non `:game-app:game-core`), vedi `settings.gradle.kts`.

| Modulo | Cartella | Ruolo |
|---|---|---|
| `:game-core` | `game-app/game-core` | Motore, delegate, UI Swing condivisa, **tutte le AI Weak/Fast/Pro** |
| `:game-headed` | `game-app/game-headed` | Client desktop (main `org.triplea.game.client.HeadedGameRunner`), shadowJar, installer install4j |
| `:game-headless` | `game-app/game-headless` | Bot server per lobby (main `org.triplea.game.server.HeadlessGameRunner`); NON è un runner AI-vs-AI |
| `:ai` | `game-app/ai` | AI extra: `FlowFieldAi`, `DoesNothingAi` |
| `:battle-calc-core` | `game-app/battle-calc-core` | Calcolo battaglie "bounded" usato dall'odds calculator |
| `:smoke-testing` | `game-app/smoke-testing` | Test end-to-end: `AiGameTest` (partite tutte-AI), compatibilità salvataggi |
| `:domain-data`, `:map-data` | `game-app/...` | Dati di dominio, parsing mappe |

## Dove vive l'AI

Package `games.strategy.triplea.ai` in `game-app/game-core/src/main/java/games/strategy/triplea/ai/`:

- `AbstractAi` — base comune di tutte le AI (implementa `Player`); `AiUtils`, `AiPoliticalUtils`,
  `RocketTargetPlanner`.
- `weak/WeakAi` — "Easy (AI)", legacy.
- `fast/FastAi` — "Fast (AI)", estende `AbstractProAi` con calcolo veloce.
- `pro/` — ProAi:
  - `ProAi` — "Hard (AI)"; costruttore `ProAi(name, label, beta)`; `beta=true` = "Hard Beta (AI)".
    Usa un `LazyBattleCalculator` statico condiviso.
  - `AbstractProAi` — orchestrazione del turno: `purchase()`, `move()` (combat/non-combat),
    `place`, retreat, scramble, casualty, politica. Crea i sotto-moduli sotto.
  - `ProData` — stato per turno (player, data, mappe unità/territori, opzioni di acquisto);
    contiene il flag `beta` (`isBeta()`) che abilita i comportamenti "Hard Beta".
  - `ProPurchaseAi` — acquisti, riparazioni, piazzamento, bid.
  - `ProCombatMoveAi` — pianificazione e esecuzione attacchi.
  - `ProNonCombatMoveAi` — movimenti non di combattimento, difesa, atterraggi aerei.
  - `ProPoliticsAi`, `ProTechAi`, `ProRetreatAi`, `ProScrambleAi`, `ProBidPlanner`.
  - `data/` — `ProTerritory`, `ProTerritoryManager`, `ProPurchaseOption(Map)`, `ProTransport`, ...
  - `util/` — `ProTerritoryValueUtils` (valore strategico dei territori), `ProOddsCalculator`,
    `ProMatches`, `ProMoveUtils`, `ProPurchaseUtils`, `ProTransportUtils`, `ProBattleUtils`, ...
  - `logging/` — `ProLogger` (log AI; livelli configurabili da UI `ProLogUi`/`ProLogWindow`,
    impostazioni salvate in Java Preferences da `ProLogSettings`).
  - `simulate/` — simulazione turni (`ProDummyDelegateBridge`, `ProSimulateTurnUtils`).

### Registrazione delle AI selezionabili

- `game-core/.../engine/framework/startup/ui/PlayerTypes.java`: tipi built-in `WEAK_AI`,
  `FAST_AI`, `PRO_AI` (etichette i18n in
  `game-core/src/main/resources/i18n/games/strategy/engine/framework/ui*.properties`, es.
  `startup.PlayerTypes.PLAYER_TYPE_AI_HARD_LABEL=Hard (AI)`).
- `game-headed/.../engine/framework/startup/mc/HeadedPlayerTypes.java`: lista mostrata nel client
  = Human + built-in + "Hard Beta (AI)" + client + "Does Nothing (AI)" + "FlowField (AI)".
  I tipi in `BETA_PLAYER_TYPE_LABELS` compaiono solo con l'impostazione "show beta features".
- Il tipo è risolto per **etichetta** (`PlayerTypes.fromLabel`).

### Dove vive Pro+ (dallo step 1)

- `game-core/.../triplea/ai/proplus/ProPlusAi.java` — `ProPlusAi extends ProAi` (beta=false),
  etichetta `ProPlusAi.PLAYER_LABEL = "Pro+ (AI)"`. Costruita con `new ProData(false, new
  ProPlusTuning())` (costruttore protetto `ProAi(name, label, proData)`). Sovrascrive solo
  `purchase`/`move`/`place` per il log `[Pro+]` (riga di inizio turno con alleanza/rischio/soglie +
  riga per fase) e poi chiama `super`. Condivide il `LazyBattleCalculator` statico di `ProAi`.
- `ai/pro/ProTuning.java` (step 2) — interfaccia dei numeri modificabili; `ProTuning.DEFAULT` =
  valori originali (Hard/Hard Beta). Letta da `ProData` (`getTuning()`).
- `ai/pro/ProDecisionRecorder.java` (step 2bis) — osservatore delle decisioni (metodi no-op di
  default, `ProDecisionRecorder.NONE` in ogni `ProData`, `ProData.setRecorder`). Agganci di sola
  registrazione in `AbstractProAi` (inizio/fine fase), `ProCombatMoveAi` (candidati, scarti con
  motivo, stadi, piano finale), `ProPurchaseAi` (unità comprate dopo ogni passo).
- `ai/proplus/diario/` (step 2bis) — diario delle decisioni: `DiaryRecorder` (implementazione,
  per AI), `GameDiary` (cartella e file della partita), `DiarySettings` (cartella, on/off),
  `Italian` (testi), `AttackRecord`. Vedi "Diario delle decisioni".
- `ai/proplus/ProPlusTuning.java` — tuning Pro+: soglie di attacco dal livello di rischio, victory
  city valutate, peso VC nella priorità degli attacchi (step 2c), attacchi "che non convengono"
  tenuti per rischio / regola VC-obiettivo (step 2d, `keepsAttackNotWorthIt`,
  `keepsLandingWithExposedTransports`). `ai/pro/ProAttackWorth.java` (step 2d) — numeri del
  controllo finale "conviene con le unità assegnate". `RiskLevel.java` — i 5 livelli. `ProPlusSettings.java` — alleanze configurabili e
  lettura/scrittura dei livelli nelle proprietà della partita.
- `ai/pro/ProPurchaseOrders`, `ProStagingOrders` (record generici), `ProPlanPurchase` (esegue il
  mix), `ProStaging` (bonus di ammassamento) — step 3b, usati solo se `ProTuning.purchaseOrders`/
  `stagingOrders` restituiscono qualcosa (default vuoto ⇒ Hard identica).
- `ai/proplus/strategia/` (step 3a) — stato maggiore: `Strategia` (modello + parsing del file
  JSON), `Strategie` (indice gioco→file, cache, avvisi), `StatoMaggiore` (scelta e stato salvati
  nelle proprietà della partita, `fix`), `PianoAttivo` (ordini per nazione/round: fase, rischio per
  fronte, obiettivi). Dati: `game-core/src/main/resources/proplus/strategia/indice.json` +
  `ww2eur40_2nd_edition.json`. Vedi "Stato maggiore e piani".
- Step 3c: `ai/proplus/MinacciaReale` (nemici reali), `ai/pro/ProThreat` (minaccia per il diario),
  `ai/proplus/strategia/Valutazione` (avanzamento del piano e lettura del nemico). Vedi "Minaccia
  reale" e "Avanzamento del piano e lettura del nemico".
- Step 3c-bis: `ProTuning.checksLandingScramble` (default = Hard Beta; Pro+ sempre) e
  `ProTuning.dropsAmphibiousStrafe` (default mai; Pro+ sotto la soglia minima del bersaglio), agganci
  in `ProCombatMoveAi`. Vedi "Step 3c-bis".
- Step OPERAZIONI ANFIBIE: `ai/proplus/OperazioniAnfibie` (esecuzione nel non-combattimento reale +
  acquisti), `ProTuning.heldUnits` (unità che il non-combattimento di Hard non muove; default vuoto),
  aggancio in `ProNonCombatMoveAi.findUnitsThatCantMove`, `Strategia.Operazione`/`Porto`,
  `PianoAttivo.getOperazioni`. Vedi "Operazioni anfibie".
- Step 3d-1: `ai/proplus/strategia/Contromosse` (cambio piano, corsa, postura, contro-obiettivi),
  `StatoMaggiore.cambia` (+ `cambi` nello stato), `PianoAttivo` (postura e contro-obiettivi del round),
  `OperazioniAnfibie.rientro` (truppe ferme a bordo). Vedi "Postura, cambio piano, contromosse".
- Step 3d-2: `ai/proplus/strategia/Tattiche` (interruttori + decisore a regole), `ai/proplus/StrumentiRitardo`
  (blocco terrestre, ritirata, blocco navale, registro), `PianoAttivo.getCaccia`/`tattica`, `ProTuning.dropsLandAttack`
  (aggancio in `ProCombatMoveAi`, default vuoto), `Strategia.Ritardo`. Vedi "Strumenti di ritardo".
- Step CONTRATTO STRATEGICO: `ai/proplus/strategia/` `Decisore` (interfaccia + `Contesto`), `DecisoreRegole`
  (default), `DecisoreFile`, `DecisoreLlm` (vuoto), `Decisori` (scelta per alleanza), `Ingresso` (stato strategico
  JSON), `Direttive` (schema, validazione, paletti); `Valutazione.inizioRound` chiama il decisore, `PianoAttivo` legge
  solo le direttive. Vedi "Contratto strategico" e `proplus/strategia/contratto-v1.md`.
- Step INTEGRAZIONE LLM: `ai/proplus/strategia/DecisoreLlm` (catena di trasporti), `Decisori` (modalita' per
  alleanza), pacchetto `ai/proplus/strategia/llm/` (`Modalita`, `Fornitore`, `ProfiloStratega` chiavi nel profilo
  utente, `ClaudeCode`, `ClientApi` + `Http`, `PromptStratega`, `UscitaLlm`, `Uso`, `Prezzi`), risorse
  `proplus/strategia/prompt-stratega-v1.md` e `prezzi-stratega.json` (game-core), `ai/proplus/TettoTrasporti`
  (paletto per alleanza), UI `StrategistPanel` (game-headed). Vedi "Stratega LLM" e "Come configurare lo stratega".
- Step ABLAZIONE: `ai/proplus/Ablazione` (interruttori per alleanza nella proprieta' `Pro+ ablazione: <alleanza>`,
  default = tutto acceso); agganci in `ProPlusTuning` (ogni override torna al valore di `ProTuning.DEFAULT` col suo
  componente spento), `PianoAttivo`, `Contromosse`, `OperazioniAnfibie.safety`, `TettoTrasporti`, `ProPlusAi`. Vedi
  "Ablazione (step ABLAZIONE)".
- Step PROVA DI VALORE: `ai/proplus/OperazioneCongiunta` (definizioni dal file `proplus/strategia/operazioni-congiunte.json`,
  interruttore `Pro+ operazione congiunta: <alleanza>`, stato `Pro+ operazione congiunta stato: <id>`), `ai/proplus/OperazioniCongiunte`
  (motore: fattibilita', riserve, posizionamento, tappe, diario), `ai/proplus/ControlloTuning` (contatore: ogni risposta del tuning
  confrontata con Hard), hook `ProTuning.combatHeldUnits` (default vuoto) + `ProMyMoveOptions.removeUnits` chiamato in
  `ProCombatMoveAi`. Vedi "Operazioni congiunte (step PROVA DI VALORE)".
- Step PROVA2: variante v2 "presa e tenuta" nello stesso motore (`OperazioniCongiunte`: contrattacco atteso al lancio,
  stato TENUTA, rinforzi, copertura aerea, tappa sul bersaglio finale; `OperazioneCongiunta.Tenuta`, stati TENUTA/FALLITA,
  `bersaglio_finale`), riepilogo `ConfrontoTenuta` (autoplay). Nessun hook nuovo nelle classi Pro. Vedi "Variante v2: presa
  e tenuta (step PROVA2)".
- Step PROVALLM: `ai/proplus/DecisoreOperazione` (interruttore `Pro+ operazione decisore: <alleanza>`, budget, uso, paracadute),
  `ai/proplus/StoricoNemico` (risposta reale del nemico), `ai/proplus/strategia/DecisioneOperazione` (contratto v1.2),
  `strategia/llm/PromptOperazione` + risorsa `proplus/strategia/prompt-operazione-v1.md`; punti di decisione in `OperazioniCongiunte`
  (`decide`, `stato`); riepilogo `ConfrontoLlm` (autoplay). Vedi "Operazioni decise da LLM (step PROVALLM)".
- Step STRATEGA LLM: voce `ai/proplus/ProPlusStrategaAi` ("Pro+ Stratega LLM (Europe 1940)", `HeadedPlayerTypes.PRO_PLUS_STRATEGA_AI`
  subito dopo "Pro+ (AI)"), `Stratega` (registrazione, livello strategico, portafoglio, riga di fine turno), `StrategaCandidati`
  (candidati dei 4 tipi + lettura dell'avversario + definizioni dinamiche), `StrategaDecisione` (contratto 1.3), `StrategaFuoriLista`,
  `StrategaDiario`, `StrategaConfig` (`proplus/strategia/stratega-llm.json`), `StrategaSimulato` (solo test/prove locali);
  operazioni dinamiche in `OperazioneCongiunta` (`DYNAMIC_PREFIX`, `tutte`, `setDinamiche`); prompt `prompt-stratega-v4.md`,
  `prompt-ordini-turno-v3.md` (`strategia/llm/PromptStrategaV4`, `PromptOrdiniTurnoV3`). Vedi "Stratega LLM completo".
- Step COERENZA STIME: `ai/proplus/StimaUnica` (una sola stima di presa e tenuta per candidati, punti di decisione ed
  esecuzione), `CauseAnnullamento` (C1-C6/giustificato registrati in automatico); in `OperazioniCongiunte` `step1Stratega`,
  `presaSenzaOperazione`, `primaDellaDecisione`, `lancio` (fattibilita'), `holdPct`/`sicuro` (attacco realistico solo per le
  operazioni dello Stratega), `raggiungibiliOra`/`sbarcabili`, `rinforziPossibili`, `trattenuteAllAcquisto` (+
  `ProPlusTuning.holdCombatForPurchase`, da `ProPlusAi.purchase` solo per le nazioni dello Stratega); prompt `prompt-stratega-v5.md`, `prompt-ordini-turno-v4.md`
  (`PromptStrategaV5`, `PromptOrdiniTurnoV4`, sostituiscono v4/v3). Vedi "Coerenza delle stime (step COERENZA STIME)".
- Step C1-bis: aerei (e ogni unita') contati per una tappa futura trattenuti o non contati (`StimaUnica.forze`,
  `OperazioniCongiunte.trattenute`/`avvicina`/`colpisceDaQui`/`combat`), cause con il calo di stima prima di C5
  (`CauseAnnullamento`), valore d'alleanza in PU con i TUV nemici distrutti (`StimaUnica.Stima.valoreAlleanza`,
  `StrategaCandidati.valoreBersaglioPu`, `stratega-llm.json` `valore_pu`). Vedi "Step C1-bis".
- Step C1-ter: un solo controllo di sicurezza per mosse e stima (`OperazioniCongiunte.passiSicuri`/`arriviSicuri`/
  `haPercorsoSicuro`/`luoghiRaccolta`), bersaglio vuoto (presa 100%/0%, `Stima.soloAerei`), TUV distrutti solo dei difensori
  presenti (`StimaUnica.destroyed`). Vedi "Step C1-ter".
- Step C2: budget difensivo calcolato (solo Stratega LLM): `ai/proplus/Difesa` (minaccia, valore, costo, piano difensivo,
  esecuzione nel non combattimento, liste dell'LLM, registro `Pro+ stratega llm difesa: <alleanza>`), `ai/proplus/Tracciamento`
  (unita' contate dalle conquiste, cause dei cali >= 30 punti), hook `ProTuning.defensePlan` + record `ai/pro/ProDefensePlan`
  (default vuoto; in `ProPurchaseAi` sostituisce la difesa di terra e limita i PU degli ordini), `StimaUnica.nemiciReali`/
  `soloNemiciReali`/`contate`, contratto 1.5 (`irrinunciabili`, `sacrificabili`). Vedi "Budget difensivo calcolato (step C2)".
- Step C2-bis: la difesa torna a Hard (solo Stratega LLM): hook `ProTuning.strategyCapPercent` (tetto degli ordini DOPO la
  difesa di Hard) e `ProTuning.defenseLists` + record `ai/pro/ProDefenseLists` (sacrificabili esclusi, irrinunciabili sempre
  difesi, in `ProPurchaseAi` e `ProNonCombatMoveAi`), record `ai/pro/ProStrategyBudget` + hook diario
  `ProDecisionRecorder.strategyBudget`; tolti `ProTuning.defensePlan` e `ProDefensePlan`. `Difesa` solo IN OMBRA (diario).
  Vedi "Difesa di Hard e budget dinamico (step C2-bis)".
- Step R2b IMPEGNO: `ai/proplus/Impegno` (prima campagna che AGISCE, interruttore `impegno` di `StrategaInterruttori`, default
  dal file dati `stratega-llm.json` `impegno.acceso_di_default` = spento), agganci in `ProPlusAi` (acquisto, non combattimento,
  piazzamento), `ProPlusTuning.purchaseOrders`/`strategyCapPercent`, `OperazioniCongiunte.forzaBersaglio`/`forzaUnBersaglio`/
  `sogliaForzata(proData, t)`; metodi nuovi in `CampagnaOmbra.Calcolo` (`fronti`, `obiettivoPer`, `valutaImpegno`); casella
  "Impegno" nel pannello Stratega (`StrategistPanel`, profilo `ProfiloStratega.impegno`, letto da `Stratega.registra`). Vedi
  "Impegno (step R2b)".
- Step R2c PREPARAZIONE E PROGRAMMI: `ai/proplus/Programmi` (config `impegno.r2c`, carico bilanciato, spola USA, Medio Oriente),
  `Impegno` (fasi, base sicura, B1-B4), hook `ProTuning.purchaseOrdersBought` e `ProTuning.reviewAttacks` (default vuoti; chiamati in
  `ProPurchaseAi` e `ProCombatMoveAi`). Vedi "Preparazione e programmi (step R2c)".
- Step R3a SBARCO COORDINATO E TEATRI: `ai/proplus/SbarcoCoordinato` (teatro, preparazione, via libera, sbarco, Regno Unito, testa di
  ponte, tetto ai trasporti), `ai/proplus/RegistroDecisioni` (`impegno-decisioni.jsonl`), hook `ProTuning.buysSeaTransports` e
  `ProTuning.amphibiousHeldUnits` (default = Hard; in `ProPurchaseAi` e `ProCombatMoveAi`), `ProPurchaseOptionMap.withoutSeaTransports`,
  `ProPlusAi.playCoordinatedLanding`; autoplay `RegistroLettura`, `ConfrontoR3a`. Vedi "Sbarco coordinato e teatri (step R3a)".
- Step R4 STRATEGIA COMPLETA: `ai/proplus/ConfigR4` (dati `impegno.r4`), `Reddito` (regola C), `Assedio` (blocco A, interruttore
  `assedio`), `SnodoAlleati` (blocco B, interruttore `alleati_r4`; snodo e ondate in `SbarcoCoordinato.teatroR4`/`viaLiberaR4`),
  `StrategaInterruttori.ASSEDIO`/`ALLEATI_R4`, `ProPurchaseOrders.Mandatory.factory` (facoltativo, usato da `ProPlanPurchase`),
  `Assedio.bombarda` dall'hook `reviewAttacks`; autoplay `MonitorR4`, `ConfrontoR4`, `Vittoria.letturaXml`/`letturaNote`. Vedi
  "Strategia completa (step R4)" e "Scelte di R4".
- Step R5 ALLEATI RIFATTI: `ai/proplus/AlleatiR5` (config `impegno.r5`, interruttore `alleati_r5`), agganci in `SbarcoCoordinato`,
  `Programmi`, `Impegno`, `SnodoAlleati`, `Reddito`, `RegistroDecisioni`, `StrategaInterruttori.ALLEATI_R5`; autoplay `ConfrontoR5`,
  `Monitor` (+`r5`). Vedi "Alleati rifatti (step R5)" e "Scelte di R5".
- Step R6 SQUADRA DI GIBILTERRA: `ai/proplus/SquadraGibilterra` (config `impegno.r6`, interruttore `squadra_gibilterra`), agganci in
  `AlleatiR5` (attivo anche con R6 per gli USA, `inizio` delega, `snodo` col sostegno), `SbarcoCoordinato.Turno` (`supportoR6`, stima con
  aerei e bombardamento, battaglia e movimento della squadra), `Programmi.spola` (niente vele prima dell'arrivo, scorte fuori squadra,
  vuoti con scorta), `Impegno` (PU 100%/80%, `quotaOperazione` + `KEY_QUOTA` = punto D, esclusione di UK/Russia/Francia), `ProPlusTuning`
  (`capitalGuardThreshold` 100 nei round di costruzione), `RegistroDecisioni`; `ProPlusAi.prepareData`/`attendiCopie` (punto 0);
  autoplay `ConfrontoR6`, `--quota-operazione`. Vedi "Squadra di Gibilterra (step R6)" e "Scelte di R6".
- Step R6b TRASPORTI PROTETTI: `ai/proplus/TrasportiProtetti` (config `impegno.r6b`, stesso interruttore `squadra_gibilterra`), agganci in
  `AlleatiR5` (`migliore`, `primoProtetto`, snodo e presa), `SbarcoCoordinato.Turno` (`zonaScarico`, `scorteUsate`, esecuzione delle
  ondate), `SquadraGibilterra` (`raduna`, `pressione`, `spola` con `maxNavi`), `Programmi.Turno` (`attaccoRealistico`, spola R6b),
  `Impegno` (seconda fabbrica negli ordini), `RegistroDecisioni` (tipi, motivi, `scriviEsterna`), `Stratega.registra` + `ProfiloStratega` +
  `StrategistPanel` (caselle "Assedio" e "Squadra di Gibilterra"); autoplay `Monitor` (`attacco_subito`), `ConfrontoR6b` +
  `r6-riferimento.json`. Vedi "Trasporti protetti (step R6b)" e "Scelte di R6b".
- Step R6c ITALIA IN CONVOGLIO: `ai/proplus/ConvoglioItalia` (config `impegno.r6c`, interruttore `italia_convoglio` sopra `assedio`,
  spento di default = Asse identico), agganci in `Assedio.acquistiItalia`, `Impegno.nonCombattimento`, `ProPlusAi` (trattenute, sbarco nel
  combattimento), `StrategaInterruttori.ITALIA_CONVOGLIO`, `RegistroDecisioni` (`italia_convoglio`), terza casella "Italia in convoglio" nel
  pannello Stratega; autoplay `Monitor` (attacchi subiti anche dalle navi italiane, `portate_africa`), `ConfrontoItalia`. Vedi "Italia in
  convoglio (step R6c)".
- Step P1 COMPITO: meccanismo generico `ai/proplus/Compiti` (motore: analisi degli ostacoli, risposta, acquisti, convoglio, sbarchi,
  registro), `Compito` (dati: risultati, parametri), `Ostacolo` (MARE/TERRA/CAPACITA/DISTANZA con i numeri), `Risposta` (regole pure:
  bersaglio, risposte, trasporti da comprare, direzione); dati `game-core/src/main/resources/proplus/strategia/compiti.json`; interruttore
  `compiti` (`StrategaInterruttori.COMPITI`, sopra `impegno`, spento di default) che sostituisce l'impegno dell'alleanza (`Impegno.attivo` →
  `Compiti.escludeImpegno`); agganci in `ProPlusAi` (acquisto, `playTask` nel combattimento e nel non combattimento), `ProPlusTuning`
  (`purchaseOrders`, `strategyCapPercent`, `buysSeaTransports`, `amphibiousHeldUnits`), `RegistroDecisioni` (tipi e motivi), casella
  "Compiti (USA)" (`ProfiloStratega.compiti`, `Stratega.registra`, `StrategistPanel`); autoplay `MonitorP1`, `ConfrontoP1` (blocco `p1` del
  riepilogo e sezione "P1"). Vedi "Compiti (step P1)" e "Scelte di P1".
- Step P2 LIVELLO ALLEANZA: `ai/proplus/Alleanza` (direzione valore/ostacoli, teste di ponte prese, risultato condiviso, contrattacco
  realistico, ricontrollo al turno di ogni contributore), `ai/proplus/ValoreDirezione` (valore letto dalla mappa: produzione, capitali,
  obiettivi nazionali `RulesAttachment.getOwnershipTest`, condizione di vittoria nemica dai trigger), `Risposta` (regole pure P2:
  `ContoDirezione`, `scegliDirezioneAlleanza`, `Condivisa`, `decidiCondiviso`, `troppoABordo`, `Uso`, `uso`), `Compito` (tipi
  `direzione_alleanza`, `testa_di_ponte`, `tenuta`, `vincolo`, `solo_direzioni`, quote per nazione, `Direzione`, `Livello`),
  `Compiti.Turno` (`squadra`, `forzaOra`, `Cassa`, `tenuta`, `difendiTenute`, `scaricaSu`, `limiteABordo`, `usate`), dati
  `compiti.json` v2, `RegistroDecisioni` (tipi `alleanza_direzione`, `alleanza_risultato_condiviso`, `compito_tenuta`,
  `compito_a_bordo`); casella "Compiti (USA + Regno Unito)"; autoplay `MonitorP2`, `ConfrontoP2` (blocco `p2`, sezione "P2"). Vedi
  "Livello alleanza (step P2)" e "Scelte di P2".
- Step P2-BIS: via il divieto dei trasporti a Hard (`KEY_TRASPORTI`, `Compiti.vietaTrasporti` tolti; `ProPlusTuning.buysSeaTransports`
  senza il ramo compiti) e via il sequestro dei trasporti vuoti e delle truppe in patria (`Compiti.usate`, `nonCombattimento`,
  `muoviTrasporti`); registro `Compiti.KEY_SCARICATE` (solo per l'autoplay); autoplay `MonitorP2` (trasporti piazzati),
  `Monitor` (`sbarchi[].unita_compito`), `ConfrontoP2.p2bis` (blocco `p2.p2bis`, tabella "P2-bis"). Vedi "Step P2-bis".
- Step P4 TRE INDICAZIONI: `ai/proplus/IndicazioniP4` (dati `proplus/strategia/p4.json`, attivazione, stato del turno per AI,
  rubinetto sul registratore del diario, righe del registro), `GuerraVicina` (A `usa_pronti`: vista di guerra sulla copia,
  valore delle zone di mare, delegato d'acquisto tradotto), `FronteCasa` (C `russia_fronte`: fabbriche al fronte, contrattacchi,
  tenuta della capitale, riparazioni); B `norvegia_presto` in `IndicazioniP4.pesoBersaglio`. Agganci NUOVI in `ProTuning` (default =
  Hard): `placeTerritoryValue` (ProPurchaseAi.purchase), `repairDamage` (ProPurchaseAi.repair), `keepsAttackInDefensiveStance`
  (ProCombatMoveAi, scarto defensive_stance), `defensePriorityBonus` (ProNonCombatMoveAi, priorita' di difesa);
  `AbstractProAi.forgetStoredFactoryMove()`. Interruttori `StrategaInterruttori.USA_PRONTI/NORVEGIA_PRESTO/RUSSIA_FRONTE`; caselle
  del pannello; autoplay `MonitorP4`, `ConfrontoP4` (blocco `p4`, sezione "P4"). Vedi "Tre indicazioni a Hard (step P4)".
- Step P5 DUE LEVE: `ai/proplus/IndicazioniP5` (dati `proplus/strategia/p5.json`, righe del registro), `ForzaSbarco` (A
  `usa_proporzione`: tre passi in ordini d'acquisto per Hard, carico nell'ultimo turno neutrale), `ScortaSbarco` (B
  `norvegia_scorta`: scorta minima dello sbarco esposto, mossa nel non combattimento). Agganci: `ProPlusTuning.purchaseOrders`
  (ordini di A per primi), `purchaseOrdersBought`, `checksLandingTransports` (solo lettura del contesto per B),
  `keepsLandingWithExposedTransports` (B tiene lo sbarco scortato); `ProPlusAi.startLevers` (acquisto) e `playLevers` (non
  combattimento, prima di Hard). Interruttori `StrategaInterruttori.USA_PROPORZIONE/NORVEGIA_SCORTA`; 2 caselle del pannello;
  autoplay `MonitorP5`, `ConfrontoP5` (blocco `p5`, sezione "P5"). Vedi "Due leve (step P5)".
- Step P6 DUE LEVE: `ai/proplus/IndicazioniP6` (dati `proplus/strategia/p6.json`, attivazione, pesi di B, righe del registro),
  `SbarcoConcentrato` (A `sbarco_concentrato`: trasporti USA carichi e forza alle basi, sbarco in forza / attesa / sbarco dopo
  l'attesa, raduno con scorta, seguito), `ScortaSbarco` in modalita' "esposta" (B `norvegia_esposta`: lo scarto per trasporti
  esposti non si applica ai bersagli col peso, scorta minima fuori dalle acque della capitale). Agganci: `ProPlusTuning`
  (`attackPriorityPlanBonus` con il peso di attacco di B nei round 1-8, `defensePriorityBonus` con il peso di tenuta fino al
  round 10, stato `p6a`); `ProPlusAi.playConcentratedLanding` (combattimento, dopo le operazioni e prima di Hard), `playLevers`
  (non combattimento), `startLevers` (seguito degli sbarchi). Interruttori `StrategaInterruttori.SBARCO_CONCENTRATO/
  NORVEGIA_ESPOSTA`; 2 caselle del pannello; autoplay `MonitorP6`, `ConfrontoP6` (blocco `p6`, sezione "P6"). Vedi "Due leve
  (step P6)".
- Step P7 TRE LEVE: `ai/proplus/IndicazioniP7` (dati `proplus/strategia/p7.json`, attivazione, regole di A, peso di B,
  indicazione di C, righe del registro), `PonteRegnoUnito` (B nel non combattimento). Agganci NUOVI in `ProTuning` con default =
  Hard: `allowsPoliticalAction` (filtro in `ProPoliticsAi`, azioni di guerra e "altre") e `excludesAttackTarget` (filtro in
  `ProCombatMoveAi` subito dopo `removeTerritoriesThatCantBeConquered`, anche dalla mappa degli attacchi). `ProPlusTuning`
  (`attackPriorityPlanBonus` + peso di B, `purchaseOrders` con C dopo `usa_proporzione`, `strategyCapPercent` vuoto con C);
  `ProPlusAi.playLevers` (B, dopo il combattimento di Hard). `ForzaSbarco.opzioniTruppe/opzioneTrasporto` ora package-private.
  Interruttori `NIENTE_NEUTRALI/PONTE_UK/PONTE_PRONTI`; 3 caselle; autoplay `MonitorP7` (`round[].p7`, `p7_eventi`), `ConfrontoP7`
  (blocco `p7`, sezione "P7"). Vedi "Tre leve (step P7)".
- Step P13 TRE LEVE IN DISEGNO FATTORIALE: `ai/proplus/LeveP13` (dati `proplus/strategia/p13.json`, interruttori, registro),
  `Taranto` (Alleati, `taranto`), `FabbricheTenute` (Asse, `fabbriche_tenute`), `BombardamentoMosca` (Asse, `bombardamento_mosca`,
  sostituisce il raid dell'assedio quando acceso). Agganci: `ProPlusAi` (`playTaranto` nel combattimento, `playLevers` nel non
  combattimento, trattenute all'acquisto, `place`), `ProPlusTuning.reviewAttacks`, `Impegno` (acquisto dei bombardieri dalla quota
  dell'assedio). `StrategaInterruttori.TARANTO/FABBRICHE_TENUTE/BOMBARDAMENTO_MOSCA`; NON nel pannello. Autoplay `MonitorP13`,
  `ConfrontoP13` (blocco `p13`, sezione "P13"). Vedi "Tre leve in disegno fattoriale (step P13)".
- Step PV1 QUATTRO CORREZIONI ALLEATE (partita vera di Matteo del 25/11): `ai/proplus/LevePv1` (dati
  `proplus/strategia/pv1.json`, interruttori, registro), `UsaCarico` (A `usa_carico`), `CapitaleOltranza` (B
  `capitale_oltranza`), `PonteAlleato` (C `ponte_alleato`, C1 e C2). Agganci: `ProPlusTuning` (`purchaseOrders` con il carico
  prima di `usa_proporzione` e la difesa della capitale, `strategyCapPercent`, `reviewAttacks`, `heldUnits`/`combatHeldUnits` con
  le unita' del ponte), `ProPlusAi` (`startLevers`, `registerPv1Purchase`, `playPv1` nel non combattimento prima di Hard,
  `playPv1AfterHard` dopo). `StrategaInterruttori.USA_CARICO/CAPITALE_OLTRANZA/PONTE_ALLEATO`; NON nel pannello. Autoplay
  `MonitorPv1`, `ConfrontoPv1` (blocco `pv1`, sezione "PV1"). Vedi "Correzioni dalla partita vera (step PV1)".
- Step P15 UCRAINA: `ai/proplus/LeveP15` (dati `proplus/strategia/p15.json`, interruttori, registro, regole pure),
  `UcrainaContrattacco` (A `ucraina_contrattacco`, nel combattimento DOPO Hard; esiti reali all'inizio del non
  combattimento), `UcrainaPresidio` (B `ucraina_presidio`, nel non combattimento prima di Hard + B3 al piazzamento prima di
  Hard). Agganci: `ProPlusAi` (`playUkraineCounterattack`, `playUkraine` dentro `playLevers`, `place`). Nessun aggancio in
  `ai/pro`. `StrategaInterruttori.UCRAINA_CONTRATTACCO/UCRAINA_PRESIDIO`; NON nella casella. Parte 1: `ponte_alleato` in
  `Stratega.ALLEATI_CONSIGLIATI` (8) + `ProfiloStratega.ponteAlleato`. Autoplay `MonitorUsaPorto` (punto 1.3), `ConfrontoP15`
  (blocco `p15`, sezione "P15"). Vedi "Russia e Ucraina (step P15)".
- Step P16 GERMANIA VELOCE E GUERRA DAL R3: `ai/proplus/LeveP16` (dati `proplus/strategia/p16.json`, interruttori, regole
  pure, divieto di guerra), `GermaniaVeloce` (quota di carri e meccanizzate); aggancio nuovo `ProTuning.reviewPurchase`
  (default false, chiamato in `ProPurchaseAi.purchase`), `ProPlusTuning.warDecision`. Autoplay `MonitorP16`, `ConfrontoP16`,
  `--quota-veloce`. Vedi "Germania veloce e guerra dal R3 (step P16)".
- Fix NON COMBATTENTI SOLI (12/12, partita vera): `ai/pro/ProNonCombatantGuard` (contraeree e ogni unita' di terra con
  difesa 0 tolte dai territori dove resterebbero sole contro un attacco di terra), hook `ProTuning.protectsNonCombatants`
  (default false = Hard) chiamato in `ProNonCombatMoveAi` (opzioni prese prima delle assegnazioni, esclusione dall'"unico
  difensore di frontiera", passata finale prima di `doMove`), `ProDecisionRecorder.nonCombatantsMoved` (riga nel diario,
  evento `non_combattenti_al_sicuro`), interruttore `StrategaInterruttori.NON_COMBATTENTI_AL_SICURO` ACCESO di default
  (anche con Pro+ nudo). Vedi "Step FIX NON COMBATTENTI SOLI" nel log.
- Step ALLEATI FORTI (13/12, dalla partita vera del 12/12): `ai/proplus/LeveAlleatiForti` (dati
  `proplus/strategia/alleati-forti.json`, interruttori, registro), `BombardamentoGermania` (`bombardamento_germania`: ordini
  d'acquisto dei bombardieri, incursioni nell'hook `reviewAttacks`, bombardieri trattenuti, basi nel non combattimento),
  `LeningradoFortezza` (`leningrado_fortezza`: raccolta a Novgorod R1-R5, piazzamento, contrattacco sugli stack isolati DOPO
  Hard). Agganci: `ProPlusTuning` (`purchaseOrders` -> `BombardamentoGermania.ordini`, `reviewAttacks`, `combatHeldUnits` con
  `withAlleatiForti`), `ProPlusAi` (acquisto, `playLevers`, `playFortressCounterattack`, `place`). Nessun aggancio in `ai/pro`.
  `Stratega.ALLEATI_FORTI` (dal 14/12 = consigliati, bombardamento compreso, + fortezza; solo autoplay), casella "Alleati forti" (tolta dal pannello il 14/12;
  `ProfiloStratega.alleatiForti` resta ma e' ignorato), autoplay `--profilo-caselle Allies=forti`, `MonitorForti`, `ConfrontoForti` (blocco `forti`, sezione "Alleati
  forti"), modalita' CI `[provaforti]` e `[completa]` (F1/F0). Vedi "Step ALLEATI FORTI" nel log.
- Step RETE DI SBARCHI (14/12, imprinting di Matteo: rete, successione, rinforzo): `ai/proplus/ReteSbarchi` (dati
  `proplus/strategia/rete-sbarchi.json`, interruttore `StrategaInterruttori.RETE_SBARCHI` spento di default; dal 16/12
  negli Alleati consigliati (`Stratega.ALLEATI_CONSIGLIATI`, 10 interruttori) con soglia di tenuta 50 (dato), soglia nella proprieta' `Pro+ rete sbarchi tenuta: <alleanza>`, autoplay `--rete-tenuta Allies=25`).
  Agisce solo dentro `SbarcoConcentrato` (USA): scelta dello sbarco in forza (`ReteSbarchi.scegli` al posto di `inForza`),
  convergenza delle truppe confinanti (`SbarcoConcentrato.convergi`), filtro dello sbarco dopo l'attesa, ordine delle zone
  di raduno (`raduno(..., rete)`: valore di rete prima della vicinanza), misura della rete a ogni round (`aggiorna`).
  Nessun aggancio in `ai/pro`. Registro tipo `rete_sbarchi` (`RETE_STATO`, `RETE_PRESA_STABILE`, `RETE_PRESA_STALLO`,
  `RETE_NODO`, `RETE_RINVIO`, `RETE_ATTESA`, `RETE_CONVERGENZA`); `SEGUITO_SBARCO` ora ha anche `importante`. Autoplay:
  `ConfrontoForti` riconosce R25/R33/R50 (F2 + rete_sbarchi, `parametri.rete_tenuta`) e scrive la tabella "Rete di
  sbarchi". Vedi "Step RETE DI SBARCHI" nel log. Correzioni 15/12: anche il Regno Unito (`nazioni`, `SbarcoConcentrato.attivo`
  vero per le nazioni della rete), zona di scarico meno minacciata (`Minacce`, `raggiunge(..., pericolo)`), esposizione dei
  trasporti (`Rischio.nemica`, `soglia_esposizione`, `Esito.ESPOSTA`, `RETE_ESPOSTA`), scorta piena nel non combattimento;
  vedi "Correzioni della rete" nel log.
- Step DIFESA AEREA (16/12, dalla partita vera del 12/12): `ai/proplus/DifesaAerea` (dati `proplus/strategia/difesa-aerea.json`,
  interruttori `StrategaInterruttori.RIPARAZIONI_MISURATE` e `CACCIA_INTERCETTORI`, spenti di default ma dal 16/12
  in entrambe le caselle consigliate (Asse anche con `niente_neutrali`; Asse 78 vittorie su 100 contro 43), PER ALLEANZA: valgono per
  ogni nazione Pro+ dell'alleanza che li accende, Asse e Alleati). Agganci: `ProPlusTuning.repairDamage` (prima di `FronteCasa`),
  `purchaseOrders` (caccia obbligatori dopo i bombardieri), `combatHeldUnits` (intercettori fuori dagli attacchi),
  `ProPlusAi.playLevers` (caccia alle fabbriche minacciate, prima di Hard), `ProPlusAi.selectUnitsQuery` (decollo degli
  intercettori: Hard non intercetta MAI, `AbstractAi.selectUnitsQuery` = null). `niente_neutrali` sull'Asse = stessi dati
  di P7 con Germans e Italians in `nazioni` (Finlandia e Bulgaria sono `Neutral_Axis`: restano attaccabili). Registro tipi
  `difesa_riparazioni`, `difesa_caccia`, `difesa_decollo`. Vedi "Step DIFESA AEREA" nel log.
- Step CATENA DI SBARCHI (17/12, rifatto il 18/12 come "catena 2", Alleati): `ai/proplus/CatenaSbarchi` (dati
  `proplus/strategia/catena-sbarchi.json`, interruttori `StrategaInterruttori.CATENA_SBARCHI` e `CATENA_NODI_33` (nodi al 33%
  invece del 50%; ha preso il posto di `catena_forte`), spenti di default, NON negli Alleati consigliati; agisce solo con
  `rete_sbarchi` acceso e per USA e Regno Unito, le prenotazioni anche per la Francia). Settore memorizzato per alleanza
  (proprieta' `Pro+ catena sbarchi: <alleanza>`, JSON con prenotazioni), scelto a inizio round (`ProPlusAi.startLevers` ->
  `inizioTurno`); filtri in `SbarcoConcentrato` (sbarco in forza, dopo l'attesa, raduno); tenuta al contrattacco coi rinforzi
  alleati (`CatenaSbarchi.tenuta`, chiamata da `ReteSbarchi.scegli`, `Scelta.rinforzi`) e prenotazioni (`prenota` dopo lo sbarco,
  `eseguiPrenotazioni` da `ProPlusAi.playLevers` per ogni nazione dell'alleanza, `unitaPrenotate` in
  `ProPlusTuning.combatHeldUnits`); rinforzo dei nodi (`rinforzaNodi` da `SbarcoConcentrato.nonCombattimento` dopo la spola);
  ordini di soli trasporti (`ProPlusTuning.purchaseOrders` -> `ordini`). Nessun aggancio in `ai/pro`. Registro tipo
  `catena_sbarchi`. Catena 3 (18/12 sera): `dal_round_per_nazione` (UK dal R4), `inizioConteggio`, rinforzo parziale,
  `nodiDaRinforzare` usato anche dal raduno di `SbarcoConcentrato`, esposizione dei trasporti ignorata in `ReteSbarchi.scegli`
  per gli sbarchi che tengono. Vedi "Step CATENA DI SBARCHI", "Step CATENA 2" e "Step CATENA 3" nel log.
- Step SBARCHI ESPOSTI (18-19/12): interruttore `StrategaInterruttori.SBARCHI_ESPOSTI` (`sbarchi_esposti`), dal 19/12 negli
  Alleati consigliati (`Stratega.ALLEATI_CONSIGLIATI`, 13 interruttori; profilo `ProfiloStratega.sbarchiEsposti`, profili PF1 con la
  casella Alleati migrati). Con la rete, uno sbarco che tiene non e' scartato per i trasporti esposti (`ReteSbarchi.sbarchiEsposti`,
  `esposizione_ignorata` nei candidati). Vedi "Step SBARCHI ESPOSTI" nel log.
- UI: `game-headed/.../startup/ui/ProPlusSettingsDialog.java` + pulsante in `SetupPanel`.
- Registrazione: `HeadedPlayerTypes.PRO_PLUS_AI` (game-headed), sempre visibile (non dietro "beta
  features"), in lista subito dopo "Hard (AI)". Non è in `PlayerTypes.getBuiltInPlayerTypes()`
  quindi il bot headless non la offre.
- Branding: `game-core/.../org/triplea/proplus/ProPlusBranding.java` — titolo
  `"TripleA Pro+ <versione>"` usato da `MainFrame` (schermata iniziale) e `TripleAFrame`
  (`"TripleA Pro+ <versione> - <nome partita>"`); riquadro info della schermata iniziale
  (`GameSelectorPanel`, "Engine Version") mostra `<versione> (Pro+)`.
- Test: `game-core/src/test/.../ai/proplus/ProPlusAiTest.java`, `HeadedPlayerTypesTest`
  (registrazione + istanziazione).

## Build, test, avvio

JDK 25 richiesto (toolchain Gradle `JavaLanguageVersion.of(25)`; `mise.toml` → temurin-25).

```bash
./gradlew :game-headed:run                 # avvia il client
./gradlew :game-headed:shadowJar           # jar eseguibile completo -> game-app/game-headed/build/libs/game-headed-<versione>.jar
./gradlew :game-core:test                  # test motore + ProAi
./gradlew :game-core:test --tests 'games.strategy.triplea.ai.pro.*'   # solo test ProAi
./gradlew :smoke-testing:test --tests games.strategy.engine.data.AiGameTest  # partite tutte-AI
./verify                                   # tutto (spotless, PMD, test, check custom)
./gradlew spotlessApply                    # formattazione
```

- Versione release: `YYYY-MM.<product-version.txt>.<git rev-list --count HEAD>` (task
  `printReleaseVersion`). Lo script `game-app/run/.build/set-game-headed-build-number` la scrive
  in `game-core/src/main/resources/META-INF/triplea/product.properties` (solo in CI, mai
  committare: i test si aspettano `0.0+00000`).
- La versione nel salvataggio è scritta ma **ignorata** in lettura (`GameDataManager`): la
  compatibilità dipende solo dalla serializzazione delle classi.
- Ambiente sandbox Claude: Maven Central a volte risponde 429 tramite proxy → ripetere il comando
  (le dipendenze scaricate restano in cache). JDK 25 scaricabile da GitHub releases Adoptium.

### Partita headless AI vs AI

**Banco Pro+ (dallo step 3c, committato)**: `smoke-testing/.../engine/data/ProPlusBenchTest`, attivo
solo con la variabile d'ambiente `PROPLUS_BANCO_XML` (percorso dell'XML della mappa, es.
`ww2eur40_2nd_edition.xml` scaricato da `triplea-maps/world_war_ii_europe`); `PROPLUS_BANCO_ROUNDS`
(4), `PROPLUS_BANCO_PIANI` (`Axis=A,Allies=1`), `PROPLUS_BANCO_SEED` (1, dadi di gioco; le
simulazioni dell'AI restano casuali), `PROPLUS_BANCO_DIARIO` (cartella del diario = l'output).
Tutte le nazioni Pro+ Equilibrato. Comando: `./gradlew :smoke-testing:test --tests
'*ProPlusBenchTest' --rerun` (senza `--rerun` Gradle salta il test se il codice non è cambiato).
Nella CI e in `:smoke-testing:test` normale è saltato.

**Runner autoplay (dallo step AUTOPLAY, al posto del banco)**: modulo `:proplus-autoplay`
(`game-app/proplus-autoplay`, main `org.triplea.proplus.autoplay.AutoplayRunner`), stesso set-up del
banco (XML letto direttamente, niente risorse della mappa, niente autosave, pause AI 0, dadi di gioco
con seme; le simulazioni dell'AI restano casuali). Mappa: `git clone --depth 1
https://github.com/triplea-maps/world_war_ii_europe` → `map/games/ww2eur40_2nd_edition.xml`.

```bash
# da Gradle (percorsi relativi alla radice del repo)
./gradlew :proplus-autoplay:run --args="--mappa /percorso/ww2eur40_2nd_edition.xml --round 2 \
  --piano Axis=A,Allies=1 --seme 1 --output build/autoplay/prova"
# da riga di comando (dopo ./gradlew :proplus-autoplay:installDist)
game-app/proplus-autoplay/build/install/proplus-autoplay/bin/proplus-autoplay --mappa ... --round 8 \
  --piano Axis=D,Allies=2 --rischio Axis=Audace,Allies=3 --tipo Axis=proplus,Allies=hard \
  --seme 4 --output out/partita --minuti 55 --nome "D / 2"
# confronto di piu' partite (una sottocartella per partita) -> <cartella>/riepilogo-generale.md
.../bin/proplus-autoplay confronto out --titolo "Prova"
```
- Parametri (per alleanza = nome XML dell'alleanza: `Axis`, `Allies`): `--mappa` (obbligatorio),
  `--round` (12, dallo step 3c-bis), `--piano` (id del piano, default `auto`), `--rischio` (1-5 o nome, default
  Equilibrato), `--tipo` (`proplus` | `hard`, default proplus; Hard = `PlayerTypes.PRO_AI`, col diario),
  `--seme` (1), `--output` (`autoplay-output`), `--minuti` (55: oltre, la partita si ferma e il
  riepilogo è "parziale"), `--nome`. Nazioni fuori dalle alleanze configurabili: Pro+ (Hard se tutte
  Hard). Uscita 0 = ok (anche parziale), 1 = errore della partita, 2 = parametri errati.
- Output: `<output>/diario/<data>_<mappa>/{diario.txt,decisioni.jsonl}` (stesso diario di Pro+, anche
  per Hard) + `<output>/riepilogo.json` e `riepilogo.md`, **riscritti a ogni fine round** (e da uno
  shutdown hook se il processo viene ucciso) ⇒ un riepilogo parziale c'è sempre.
- Riepilogo (`Monitor` legge il tabellone tra uno step e l'altro, `Riepilogo` scrive): per round e
  nazione PU (cassa a fine round), reddito (`ProUtils.getPlayerProduction`), PU difesa (passi
  `defend_land` + `capital_emergency` del diario, valorizzati con i costi TUV), PU piano (passo
  `plan`), PU spesi (`acquisti_totale`), TUV, territori di terra; VC per alleanza con i nomi; per le
  alleanze Pro+ piano, stato (`storico` dello stato maggiore) e lettura dell'avversario (più probabile,
  reale, probabilità del reale, corretta); dichiarazioni di guerra (coppie che passano in guerra, con
  la nazione di turno); capitali cadute/liberate; top 5 battaglie per TUV perso (attaccante+difensore,
  da `BattleRecordsList`, campi letti per riflessione) con win% stimata ed esito del diario
  (`esito_battaglia`); esito (vincitori dell'`EndRoundDelegate` ⇒ "vittoria Asse/Alleati", altrimenti
  "nessuna entro N round") e VC finali. Step 3c-bis: trasporti per nazione a fine round (colonna
  "Trasporti"). Dallo step OPERAZIONI ANFIBIE **sbarchi veri** (`Monitor.recordLandings`, dopo ogni
  passo di movimento): unità di terra della nazione di turno nella lista `unloaded` di un trasporto,
  in un territorio che a inizio turno della nazione era di un nemico in guerra (assalto anfibio nel
  combattimento, o territorio preso nel turno se scaricate nel movimento); scaricare su terra propria
  o alleata non conta. JSON `sbarchi` [{round, nazione, alleanza, territorio, unita, fase}],
  `unita_sbarcate` per round e alleanza, `primo_sbarco_vero` per alleanza, `primo_sbarco_europa` =
  primo sbarco vero di British/Americans (`Monitor.WESTERN_ALLIES`) in `Monitor.EUROPE` (prima:
  battaglie o presenze, sostituito). **Trasporti inattivi** (`trasporti_inattivi` per nazione e
  round): trasporti puri della nazione fermi (`alreadyMoved` 0), vuoti e senza scarichi a fine del
  suo movimento non di combattimento. Dal diario: `operazioni` (eventi `operazione_anfibia`),
  `attacchi_regno_unito` (eventi `attacco` tedeschi su United Kingdom/Scotland), `pu_riparazioni`.
- **D'ora in poi niente banchi lunghi in sandbox**: verifica breve locale (UNA partita da 2 round,
  ~1 min) + autoplay in CI (sotto). Il banco `ProPlusBenchTest` resta per compatibilità.
- Test: `:proplus-autoplay:test` (`AutoplayTest`: parametri, PU dal diario, markdown, confronto).

## Autoplay in CI (`.github/workflows/proplus-autoplay.yml`)

- Trigger: job `autoplay` di `proplus-release.yml` (dopo `build`, workflow riutilizzabile
  `workflow_call`, 12 round, 6 configurazioni × 2 semi = 12 partite dallo step 3c-bis; dallo step
  OPERAZIONI ANFIBIE 7 configurazioni = 14 partite, aggiunta **B/1** in coda dopo Hard, così gli id
  delle altre restano uguali): la release è già pubblicata, quindi non la blocca né la
  modifica. **Solo se il messaggio dell'ultimo commit del push contiene `[autoplay]`** (regole di
  consumo, sotto). **`workflow_run` e `workflow_dispatch` non funzionano**: GitHub li accetta solo per
  workflow presenti sul branch di default (`main` = upstream, non si tocca): verificato, `gh workflow
  run` ⇒ "HTTP 404: workflow proplus-autoplay.yml not found on the default branch".
  `workflow_dispatch` (input `round`, `partite` = prime N configurazioni di A/1, A/2, D/1, D/2, C/1,
  Hard, `semi` = semi per configurazione (2, max 4), `piani` = es. `A/1,B/2,hard`) resta nel file per quando/se il file sarà su `main`. Ripetere a mano oggi:
  Actions → run di "ProPlus Release" → "Re-run all jobs" (rifà anche la release).
- Job: `prepare` (installDist + XML della mappa + matrice, artefatto `autoplay-kit`), `play` (matrice,
  max-parallel 6, fail-fast off, timeout 30 min, `--minuti 25`, semi 1..N **uguali per ogni
  configurazione** (id `<n>-Asse-A-Alleati-1-seme<s>`), rischio Equilibrato per entrambe, artefatto
  `partita-<id>`), `publish` (anche se qualche partita fallisce: cartella vuota = "FALLITA" nel
  confronto; `riepilogo-generale.md` con: tabella per partita (VC a 1/3, 2/3 e fine = round 4/8/12,
  PU finali, esito), **tabella per configurazione** (chiave = tipi + piani, es. "Pro+ A / Pro+ 1";
  media dei semi: VC, vittorie col round, PU finali) e **lettura per configurazione** (per round:
  probabilità media del piano reale + partite con lettura corretta, colonna "Media" con % OK),
  primo sbarco alleato in Europa e trasporti per nazione a fine partita, lettura per partita e round,
  PU difesa/piano/spesi; dallo step OPERAZIONI ANFIBIE sezione "Sbarchi veri e trasporti" (per partita:
  primo sbarco vero per alleanza, unità sbarcate e trasporti inattivi in tutta la partita, operazioni
  bloccate; per configurazione: partite con sbarco alleato entro R6, round medio del primo sbarco,
  sbarcate e inattivi per round; operazioni bloccate con i motivi più frequenti; attacchi tedeschi
  alle isole britanniche); `autoplay.zip`; release **`autoplay-latest`** ricreata sul commit
  testato, prerelease, note con commit/data/run; non pubblica se `proplus` è già a un commit più nuovo,
la cui run pubblicherà). `proplus-latest` mai toccata.
- Dallo step INTEGRAZIONE LLM, **solo se esiste il secret `ANTHROPIC_API_KEY`** (`secrets: inherit` dal job
  `autoplay` di `proplus-release.yml`; senza secret niente errori, le partite non entrano nella matrice): 4 partite
  in coda con lo stratega LLM (Claude Haiku, `--decisore <alleanza>=llm`, chiave passata come variabile d'ambiente
  solo a quei job): `<n+1>-LLM-Alleati-vs-Asse-A-seme1/2` (Alleati LLM, Asse A regole) e
  `<n+2>-LLM-Asse-vs-Alleati-1-seme1/2` (Asse LLM, Alleati 1 regole), piani di partenza Axis=A, Allies=1 (confronto
  con A/1). Dallo step LLM-3: **4 semi** per le due configurazioni LLM, 2 partite `<n+3>-Sonnet-Alleati-vs-Asse-A-
  seme1/2` (Alleati con Claude Sonnet 5.5) e A/1 a regole anche con i semi 3 e 4 (`1-Asse-A-Alleati-1-seme3/4`):
  24 partite. Sezione "Confronto per configurazione" nel `riepilogo-generale.md`: VC finali, sbarchi veri per
  alleanza, % lancia/attendi/annulla (stratega + ordini dell'alleanza LLM, o regole Alleati), posture, costo per
  partita. Nel `publish`, dopo il confronto, `proplus-autoplay qualita autoplay --n 30 --output autoplay/qualita`
  (test di qualita' su 30 stati strategici delle partite, nello zip e nel sommario della run) e, dallo step LLM-2,
  `qualita autoplay --n 30 --livello ordini --output autoplay/qualita-ordini`. Le 14 partite
  solo-regole restano il riferimento.
- **Modalita' "confronto" (step CONFRONTO CONTRO HARD)**: `[confronto]` nel messaggio del commit di testa (in
  alternativa a `[autoplay]`) ⇒ input `modalita: confronto` del workflow riutilizzabile. 12 round, rischio base
  Equilibrato, **semi 1-4 per ogni configurazione**: 1 `Hard-vs-Hard` (riferimento), 2 `Asse-ProPlus-A-vs-Hard`, 3
  `Asse-ProPlus-D-vs-Hard`, 4 `Hard-vs-Alleati-ProPlus-1`, 5 `Hard-vs-Alleati-ProPlus-2`, 6 `Asse-Haiku-vs-Hard`
  (`--decisore Axis=llm`, piano di partenza A), 7 `Hard-vs-Alleati-Haiku` (`Allies=llm`, piano 1); 6 e 7 solo col
  secret (senza: 20 partite, nessun errore). Niente test di qualita' in questa modalita'. Il `riepilogo.json` di ogni
  partita ha `tuv_perso` per alleanza (somma su TUTTE le battaglie, `Riepilogo.lostTuv`). Nel
  `riepilogo-generale.md` la sezione **"Confronto contro Hard"** (`ConfrontoHard`, scritta solo se ci sono "Hard /
  Hard" e almeno una configurazione con un solo lato non Hard): tabella per configurazione (VC R4/R8/R12 con min-max,
  vittorie col round, PU e reddito finali, TUV perso, capitali perse = eventi "caduta" delle capitali dell'alleanza,
  sbarchi veri), tabella del lato che cambia (valori del lato con min-max e ds sui semi, Δ dalla media dello stesso lato
  in Hard vs Hard, rapporto TUV = perso dal nemico / perso dal lato) e "Risposta" per lato e tipo di AI (piani
  insieme). Verdetto sulle VC finali del lato: "piu' forte"/"piu' debole" se |Δ| > max(0,5, ds media dei due gruppi),
  altrimenti "non distinguibile" (indice semplice, non un test statistico).
- **Modalita' "ablazione" (step ABLAZIONE)**: `[ablazione]` nel messaggio del commit di testa (ha la precedenza su
  `[confronto]`) ⇒ input `modalita: ablazione`. Solo regole (nessuna chiave LLM passata, nessun costo API), 12 round,
  Equilibrato, **semi 1-6 per ogni configurazione**, 10 configurazioni = 60 partite: 1 `Asse-ProPlus-A-vs-Hard`, 2
  `Asse-A-senza-rallentamento`, 3 `Asse-A-senza-rischio-fronte`, 3b `Asse-A-senza-flotta`, 4 `Asse-ProPlus-nudo-vs-Hard`
  (piano A impostato, ignorato), 5 `Hard-vs-Alleati-ProPlus-1`, 6a `Alleati-1-senza-trasporti-sbarco`, 6b
  `Alleati-1-senza-soste-sicure`, 7 `Hard-vs-Alleati-ProPlus-nudo`, 8 `Hard-vs-Hard`. Opzione del runner `--ablazione
  Axis=c1+c2,Allies=nudo`; `riepilogo.json` `parametri.ablazione`; etichetta della configurazione con " [senza c1, c2]" o
  " [nudo]" (non si mescola con "Pro+ attuale"). Nel `riepilogo-generale.md`, dopo "Confronto contro Hard", la sezione
  **"Ablazione dei componenti Pro+"** (`ConfrontoAblazione`): rumore di Hard vs Hard, per configurazione VC R12 del lato
  (min-max, ds), Δ da Hard vs Hard e da "Pro+ attuale" (stesso piano) con "rumore" se |Δ| <= max(0,5, ds media), TUV
  perso per alleanza, reddito finale, sbarchi veri, round in RALLENTAMENTO; poi i componenti dal piu' dannoso al piu'
  utile ("costa / aiuta / rumore"); avviso ⚠ se "Pro+ nudo" e' distinguibile da Hard. Niente test di qualita'.
- **Modalita' "conferma" (step CONFERMA)**: `[conferma]` nel messaggio del commit di testa (precedenza su `[ablazione]` e
  `[confronto]`) ⇒ input `modalita: conferma`. Solo regole, 12 round, Equilibrato, **semi 101-112** (mai usati prima), 4
  configurazioni = 48 partite: a `Hard-vs-Hard`, b `Asse-ProPlus-nudo-vs-Hard`, c `Asse-ProPlus-A-vs-Hard`, d
  `Asse-A-senza-rischio-fronte`. Nel `riepilogo-generale.md` la sezione **"Statistica del confronto contro Hard"**
  (`ConfrontoConferma`, scritta quando c'e' "Hard / Hard" e almeno una configurazione con un solo lato non Hard): per
  configurazione VC R12, reddito finale e TUV perso per alleanza come media ± ds [errore standard]; differenze del lato
  che cambia (VC R12, reddito) da Hard vs Hard e, per le configurazioni con componenti spenti, da "Pro+ attuale", con
  intervallo al 95% del **t di Welch** (gradi di liberta' di Welch-Satterthwaite, quantile con l'espansione di
  Cornish-Fisher, tabella sotto 3 gradi) ed esito "esclude / include lo 0", piu' i semi per configurazione per un test
  al 5% con potenza 80% a quella differenza. Pooling di run diverse: comando `confronto` su una cartella con le
  sottocartelle (anche collegamenti) di tutte le partite.
- **Modalita' "varianza" (step VARIANZA)**: `[varianza]` nel messaggio del commit di testa (precedenza su tutte le altre)
  ⇒ `modalita: varianza`. Solo regole, 12 round, Equilibrato, 30 partite nella stessa run: Hard vs Hard e Asse Pro+
  nudo sui semi 1-6 e 101-106 + replica di nudo sui semi 1-6; id `<n>-<config>-r<replica>-seme<seme>`, matrice
  **mescolata per seme** (le configurazioni girano affiancate nel tempo, non a blocchi). Ogni `riepilogo.json` ha
  `tempi` (`Tempi`: per nazione turni, secondi medi/max/totali per turno = somma dei passi della nazione nel round,
  passo piu' lento, `ambiente` con CPU, processori, memoria, java, runner, carico). Sezione **"Varianza tra run"**
  (`ConfrontoVarianza`, scritta solo con id `-r<n>-seme<s>`): per configurazione x gruppo di semi (1-99 / 100+) x
  replica VC R12 del lato con IC 95% (t di Student), durata della partita e del turno del lato; differenze (gruppo di
  semi, replica, contro Hard vs Hard) con IC di Welch; correlazione tra repliche sullo stesso seme; correlazione durata
  / VC (Fisher); VC per macchina.
- **Modalita' "prova" (step PROVA DI VALORE)**: `[prova]` nel messaggio del commit di testa (precedenza su tutte le altre) ⇒
  `modalita: prova`. Solo regole, 12 round, Equilibrato, **semi 201-235** (mai usati prima), 4 configurazioni = 140 partite,
  matrice **mescolata per seme**, `max-parallel` 20 (solo in questa modalita'): 1 `Asse-nudo-vs-Hard`, 2 `Asse-nudo-Egitto-vs-Hard`
  (`--operazione Axis=egitto`), 3 `Hard-vs-Alleati-nudo`, 4 `Hard-vs-Alleati-nudo-Francia` (`--operazione Allies=francia`).
  Opzione del runner `--operazione Axis=egitto,Allies=francia`; `riepilogo.json`: `parametri.operazione`, `operazioni_congiunte`
  (stato salvato di ogni operazione con gli eventi), `controllo_nudo` (conteggi per nazione e round), per round
  `bersagli_operazioni` (proprietario del bersaglio di ogni operazione). Etichetta della configurazione con " + operazione <id>".
  Sezione **"Prova di valore: operazioni congiunte"** (`ConfrontoProva`, scritta solo se una partita ha un'operazione): per
  configurazione VC R12 del lato (media ± ds [es], IC 95%), reddito finale, TUV perso, contatore nudo; effetto dell'operazione
  (operazione − nudo, stesso lato) con IC di Welch, semi per l'80% di potenza e verdetto (vale = Δ ≥ 1 e IC che esclude 0;
  promettente = Δ > 0 e IC che arriva a +1; non vale = altrimenti); andamento (avviate, completate, annullate, rinvii, attese,
  tappa 2 approvata/attacco fatto, TUV perso per tappa, bersaglio preso e tenuto dopo 1 e 2 round, round obiettivo iniziale) con
  i motivi; bersaglio dell'alleanza a fine partita con e senza operazione; elenco dei round con differenze del contatore.
- **Modalita' "prova2" (step PROVA2)**: `[prova2]` nel messaggio del commit di testa (precedenza su `[prova]` e tutte le altre) ⇒ `modalita:
  prova2`. Stesse 4 configurazioni di `[prova]` (le operazioni sono ora la variante v2), **semi 301-335** (mai usati), 140 partite, matrice
  mescolata per seme, `max-parallel` 20, solo regole. `riepilogo.json`: per round `territori_operazioni` (proprietario di ogni bersaglio e
  bersaglio finale: Egypt, Normandy Bordeaux, France). Dopo "Prova di valore" la sezione **"Presa e tenuta"** (`ConfrontoTenuta`, scritta
  se un'operazione ha la tenuta): per operazione i bersagli dell'alleanza per round (Egitto R3/R6/R9/R12, Normandy e France R8/R10/R12) con e
  senza operazione e Δ a fine partita con IC 95% (differenza di proporzioni, approssimazione normale); esiti (tenuta iniziata, gia' presa
  senza operazione, COMPLETATA, FALLITA persa con round tenuti, FALLITA senza presa, ancora in tenuta, ANNULLATA, rinvii e annullamenti per
  contrattacco atteso, presidi lasciati a Hard; Francia: testa di ponte tenuta, tappe su Parigi valutate/eseguite/approvate, Parigi presa e
  tenuta a fine partita); TUV perso per alleanza con Δ e IC di Welch; **calibrazione** per fasce di 20%: tenuta stimata al lancio (bersaglio
  preso nello stesso round; reale = ancora dell'alleanza dopo `tenuta.round` round) e a ogni `stima_tenuta` (reale = ancora dell'alleanza a
  fine del round dopo).
- **Modalita' "provallm" (step PROVALLM)**: `[provallm]` nel messaggio del commit di testa (precedenza su tutte le altre) ⇒ `modalita:
  provallm`. 12 round, Equilibrato, **semi 401-435** (mai usati), matrice mescolata per seme, `max-parallel` 20: 1 `Asse-nudo-vs-Hard`, 2
  `Asse-nudo-Egitto-LLM-vs-Hard` (`--operazione Axis=egitto --operazione-decisore Axis=llm:claude-sonnet-5-5`), 3 `Hard-vs-Alleati-nudo`, 4
  `Hard-vs-Alleati-nudo-Francia-LLM`; 2 e 4 solo col secret (senza: 70 partite, nessun errore). **Tetto rigido della run 40 USD** diviso tra
  le partite LLM (`--budget-operazioni` = 40 / 70 = 0,5714 per partita): la somma non puo' superarlo. La chiave va solo ai job con
  `matrix.opllm` o `matrix.decisore`. `riepilogo.json`: `parametri.operazione_decisore`, `budget_operazioni_usd`, `operazioni_llm_uso`; le
  decisioni sono in `operazioni_congiunte.<id>.decisioni`. Etichetta "... + operazione egitto decisa da LLM". Dopo "Presa e tenuta" la
  sezione **"Decisioni LLM delle operazioni congiunte"** (`ConfrontoLlm`): decisioni per tipo e azione, diverse dalla formula, ripieghi con i
  motivi, calibrazione LLM contro formula sulle stesse decisioni (fasce 20%, errore medio pesato, Brier), costo totale/per partita.
- **Modalita' "smoke" (step STRATEGA LLM)**: `[smoke]` nel messaggio del commit di testa (precedenza su tutte le altre) ⇒ `modalita:
  smoke`. Controllo, non misura di forza: 12 round, Equilibrato, **semi 1001-1006** (step C2-bis, `--tetto-strategia 70`; 901-906 C2, prima 801-806,
  701-706, 601-606, 501-506), 2 configurazioni = 12 partite (`1-Asse-Stratega-LLM-
  vs-Hard`, `2-Hard-vs-Alleati-Stratega-LLM`), matrice mescolata, `max-parallel` 6, tetto per partita min(2, 30/12) = 2 $ (run <= 24 $,
  tetto 30 $). La chiave va ai job con `matrix.stratega`; senza secret le partite girano lo stesso (paracadute = Hard). Sezione
  "Stratega LLM: controllo [smoke]" (`ConfrontoSmoke`): stato, round decisi/senza LLM, chiamate, costo, ripieghi per livello e motivo,
  operazioni per tipo (avviate, eseguite, completate, fallite, annullate, in corso), rifiutate per motivo, calibrazione per fasce
  (livello strategico: stima a inizio round contro bersaglio dell'alleanza a fine durata; ordini: `prob_llm` contro `esito_reale`), VC
  finali solo informative. Dallo step COERENZA STIME: colonna "Eseguite dal motore" (offensiva/sbarco: tappa 1 mossa dal
  motore o tappa 2 approvata con l'attacco forzato; tenuta/rinforzo: presidio tenuto o rinforzato dal motore) e colonna separata "Prese da Hard (senza
  operazione)"; sottosezione "Coerenza delle stime": cause degli annullamenti, artefatti C1-C5 / avviate, offensive+sbarchi
  eseguiti dal motore / avviati, mediana |stima del candidato - prima stima al punto di decisione| (punti di successo e di
  tenuta), blocchi del motore (tetto di perdita, sicurezza raduni, quota PU, candidati scartati, riavvii rifiutati);
  calibrazione per tipo (stima dell'LLM) e della stima unica del motore al lancio per tipo.
- **Modalita' "diagnosi" (step R0)**: `[diagnosi]` nel messaggio del commit di testa (precedenza su tutte le altre) ⇒ `modalita:
  diagnosi`. 12 round, Equilibrato, **semi 1101-1110** (mai usati prima), matrice mescolata per seme, `max-parallel` 20, 5
  configurazioni = 50 partite: a `Hard-vs-Hard`, b `Asse-Stratega-senza-chiave-vs-Hard` (nessuna chiave al job: paracadute, nessuna
  operazione, nessuna lista), c `Asse-Stratega-LLM-vs-Hard`, d `Asse-Stratega-senza-liste-vs-Hard` (`--stratega-spento Axis=liste`), e
  `Asse-Stratega-senza-tenute-vs-Hard` (`--stratega-spento Axis=tenute`). La chiave va solo a c, d, e (`matrix.stratega`); tetto della
  run 15 $ diviso sulle 30 partite LLM (0,5 $ a partita). `riepilogo.json` `parametri.chiave_llm` (solo vero/falso, mai la chiave) e
  `parametri.stratega_spento`; etichetta della configurazione "Stratega LLM [senza chiave] / [senza liste] / [senza tenute]". Sezione
  **"Diagnosi Stratega (R0)"** (`ConfrontoDiagnosi`, scritta con "Hard / Hard" e almeno una configurazione Stratega contro Hard): per
  configurazione VC R12 del lato (media ± ds, min-max), reddito finale, TUV perso, capitali cadute; differenze di ogni configurazione
  Stratega da Hard vs Hard e di "[senza liste]"/"[senza tenute]" dallo Stratega completo, con IC 95% di Welch (`ConfrontoConferma.Welch`)
  ed esito "esclude / include lo 0"; per "[senza chiave]" il contatore di `ControlloTuning` (domande, differenze, risposte "operazione").
- **Modalita' "correzioni" (step R1)**: `[correzioni]` nel messaggio del commit di testa (precedenza su tutte le altre) ⇒
  `modalita: correzioni`. Stessi semi di R0 (1101-1110), 12 round, Equilibrato, mescolata, `max-parallel` 20, 4 configurazioni = 40
  partite: a `Hard-vs-Hard`, c `Asse-Stratega-LLM-vs-Hard`, f `Hard-vs-Alleati-Stratega-LLM`, g `Asse-Stratega-regole-vs-Hard`
  (linea di base a regole `--stratega-regole si`, nessuna chiave, costo 0). Chiave solo a c e f, tetto 15 $ sulle 20 partite LLM (0,75 $
  a partita). Etichetta "Stratega LLM [regole]"; la sezione "Diagnosi Stratega (R0)" confronta anche g con c e mostra i contatori
  dello Stratega (round decisi/senza LLM, tentativi falliti, menu vuoto, unita' contate non mosse, piani di Hard ricalcolati).
- **Modalita' "ombra" (step R2a)**: `[ombra]` nel messaggio del commit di testa (precedenza su tutte le altre) ⇒ `modalita: ombra`.
  Semi 1101-1110 (come R0/R1), 12 round, Equilibrato, mescolata, `max-parallel` 20, 3 configurazioni = 30 partite: a `Hard-vs-Hard`,
  c `Asse-Stratega-LLM-vs-Hard`, f `Hard-vs-Alleati-Stratega-LLM` (tenute spente = il nuovo default, ombra accesa). Chiave solo a c e f,
  tetto 15 $ sulle 20 partite LLM. Sezione **"Campagne in ombra"** (`ConfrontoOmbra`, da `stratega_llm.<alleanza>.ombra`).
  Opzione nuova del runner `--stratega-acceso Axis=tenute` (riaccende un interruttore spento di default; etichetta "[con tenute]").
  **Dallo step R2a-bis** `[ombra]` = 2 configurazioni SENZA chiave (costo API 0), 20 partite: b1 `Asse-Stratega-senza-chiave-vs-Hard`,
  b2 `Hard-vs-Alleati-Stratega-senza-chiave` (lo Stratega senza chiave gioca come Hard: l'ombra misura Hard).
- **Modalita' "impegno" (step R2b)**: `[impegno]` nel messaggio del commit di testa (precedenza su tutte le altre) ⇒ `modalita:
  impegno`. Semi 1101-1110, 12 round, Equilibrato, mescolata, `max-parallel` 20, 3 configurazioni = 30 partite SENZA chiave (costo API
  0): a `Hard-vs-Hard`, c1 `Asse-Stratega-impegno-vs-Hard` (`--stratega-acceso Axis=impegno`), c2 `Hard-vs-Alleati-Stratega-impegno`
  (`--stratega-acceso Allies=impegno`). Campo nuovo della matrice `acceso` ⇒ `--stratega-acceso` (prima il workflow non lo passava).
  Etichetta "Stratega LLM [senza chiave] [con impegno]". Sezione **"Impegno (step R2b)"** (`ConfrontoImpegno`, da
  `stratega_llm.<alleanza>.impegno`).
  **Dallo step R2c** semi 1101-1120 (60 partite, sempre senza chiave) e sezione "Impegno (step R2b, R2c)" con la sottosezione "Step R2c".
  **Dallo step R3a** semi 1121-1140 (60 partite, senza chiave), sezione "Impegno (step R2b, R2c, R3a)" con la sottosezione "R3a: sbarco
  coordinato e teatri" (`ConfrontoR3a`, dal registro `impegno_decisioni` e dai campi `regioni`/`nord_africa_asse` di `Monitor`).
- **Modalita' "completa" (step PARTITA COMPLETA)**: `[completa]` nel messaggio del commit di testa (precedenza su tutte le altre) ⇒
  `modalita: completa`. Hard vs Hard **fino alla vittoria**, semi 1101-1103 (3 partite), senza chiave (costo API 0), tetti di sicurezza
  `--round 60` e `--minuti 120`, job `play` con `timeout-minutes` 135 (solo in questa modalita'; 30 nelle altre; limite dei runner
  ospitati 6 h per job). Opzione del runner `--fino-a-vittoria si`: a ogni fine round l'autoplay valuta le condizioni dei **trigger di
  vittoria della mappa** (`Vittoria`, con il bridge fittizio del pannello obiettivi) e ferma la partita quando restano vere per un round
  intero (vere a fine round N e N+1 ⇒ vittoria al round N+1, `Vittoria.ROUNDS_HELD` = 1). **Il motore da solo non chiude mai questa
  mappa**: `TriggerAttachment.triggerVictory` usa il testo `victory` del trigger come chiave di `notifications.properties` e la chiave
  non c'e' (il file della mappa ha solo 3 messaggi di guerra; l'autoplay inoltre non carica le risorse della mappa) ⇒ `signalGameOver`
  non viene mai chiamato (vale anche nel client di Matteo). Al tetto senza vincitore: stato "stallo: tetto di N round/minuti senza
  vincitore", `esito.stallo` = true, uscita 0 (non errore). `riepilogo.json`: `parametri.fino_a_vittoria`, `vittoria` (round in cui la
  condizione era vera per alleanza, vincitore, round), `esito.round_vittoria`; `tempi.per_round_s` (secondi di tutti i passi del round,
  scritto in tutte le modalita'). Sezione **"Partite complete (fino alla vittoria)"** (`ConfrontoCompleta`, solo con
  `fino_a_vittoria`): per partita esito, round della vittoria, round giocati, durata, s/round per fasce R1-R12, R13-R24, R25-R36, R37+;
  per partita VC e reddito / TUV per nazione ogni 4 round e capitali cadute/liberate col round; stima della CI per 60 partite complete
  (20 in parallelo). Senza `--fino-a-vittoria` il runner si comporta come prima.
  **Dallo step R4** `[completa]` = 5 configurazioni x 40 semi 1141-1180 = 200 partite senza chiave (costo 0), mescolate per seme,
  `max-parallel` 20: a `Hard-vs-Hard`, c1 `Asse-impegno-vs-Hard` (`Axis=impegno`), c1n `Asse-impegno-assedio-vs-Hard`
  (`Axis=impegno+assedio`), c2 `Hard-vs-Alleati-R3a` (`Allies=impegno`), c2n `Hard-vs-Alleati-R3a-R4` (`Allies=impegno+alleati_r4`);
  `publish` timeout 45 min, riepilogo nel sommario della run troncato a 900 KB (completo nello zip). Tabelle per configurazione in
  "Partite complete" (`ConfrontoR4`).
  **Dallo step R5** `[completa]` = 4 configurazioni x 40 semi 1181-1220 = 160 partite senza chiave: a `Hard-vs-Hard`, e1
  `Hard-vs-Alleati-R5` (`Allies=impegno+alleati_r5`), e2 `Asse-impegno-assedio-vs-Hard` (`Axis=impegno+assedio`), e3
  `Asse-assedio-vs-Alleati-R5` (entrambe le alleanze Stratega senza chiave); sottosezione "R5" (`ConfrontoR5`).
  **Dallo step R6** `[completa]` = 5 configurazioni x 40 semi 1221-1260 = 200 partite senza chiave: a `Hard-vs-Hard`, f1
  `Hard-vs-Alleati-squadra` (`Allies=impegno+squadra_gibilterra`), e2 `Asse-impegno-assedio-vs-Hard` (quota 70), f3
  `Asse-assedio-vs-Alleati-squadra`, g `Asse-assedio-quota80-vs-Hard` (campo `quota` della matrice ⇒ `--quota-operazione Axis=80`);
  sottosezione "R6" (`ConfrontoR6`).
  **Dallo step P4** `[completa]` = 5 configurazioni x 40 semi 1501-1540 = 200 partite senza chiave, Asse sempre impegno+assedio
  (quota 70): e2 Alleati Hard, q1 `Allies=usa_pronti`, q2 `Allies=norvegia_presto`, q3 `Allies=russia_fronte`, q4 tutte e tre;
  sezione "P4" (`ConfrontoP4`, riferimento = la configurazione con gli Alleati di Hard).
  **Dallo step P6** `[completa]` = 5 configurazioni x 40 semi 1581-1620 = 200 partite senza chiave, Asse impegno+assedio (quota
  70): e2 Alleati Hard, s1 `usa_proporzione`, s2 `usa_proporzione+sbarco_concentrato`, s3 `norvegia_presto+norvegia_esposta`, s4
  tutte e quattro; sezione "P6" (`ConfrontoP6`, riferimento = gli Alleati di Hard; s2 anche contro s1).
  **Dallo step P7** `[completa]` = 9 configurazioni x 120 semi 1621-1740 = 1080 partite senza chiave, Asse impegno+assedio (quota
  70): e2, s1, s2 (Base = `usa_proporzione+sbarco_concentrato`), s5 Base+`niente_neutrali`, c1 Base+`ponte_uk`, c2 c1+`ponte_pronti`,
  c3 Base+`niente_neutrali`+`ponte_uk`, c4 c3+`ponte_pronti`, c5 c4+`norvegia_presto+norvegia_esposta`. **Ogni job gioca 5 partite di
  fila** (216 job, sotto il limite di 256 job di una matrice comunque lo si conti; budget del job 340 minuti, ogni partita al massimo
  120 o meno se il budget finisce), in ordine di seme (1621-1700 prima). L'elenco completo e' in `autoplay-kit/partite.json` (1080
  voci non stanno in una variabile d'ambiente); l'uscita `gruppi` sostituisce `matrix`. `[prova7]` = s5, c1, c2 x semi 1621-1625 (15
  partite, una per job): la prova breve. Sezione "P7" (`ConfrontoP7`: i sette confronti, F1-F4).
  **Dallo step P13** `[completa]` = 000..111 (taranto, fabbriche_tenute, bombardamento_mosca; Asse impegno+assedio, Alleati
  finali) + r0, r1 (Asse Hard contro Alleati finali senza/con taranto) x semi 2221-2340 = 1200 partite senza chiave in due blocchi
  (semi fino a 2280, poi il resto), download degli artefatti uno alla volta in tutti i publish; `[prova13]` = 100, 010, 001, 000 x semi
  2221-2225. Sezione "P13" (`ConfrontoP13`).
- Download: `https://github.com/matteoposterli-netizen/triplea/releases/download/autoplay-latest/autoplay.zip`.

## Regole di consumo della CI (decise da Matteo, 2026-11-08)

Dopo che le Actions del fork si erano fermate (step 3d-1):
- `proplus-release.yml`: `paths-ignore: '**.md'` ⇒ un push di sola documentazione non lancia nulla;
  `concurrency` del workflow `proplus-release-<ref>` con `cancel-in-progress: true` ⇒ una run nuova
  annulla quella vecchia dello stesso branch (release e autoplay compresi); job `changes` (ubuntu)
  ⇒ `powershell-tests` (Windows, minuti x2) solo se il push cambia qualcosa sotto `proplus/` (o run
  manuale/branch nuovo; dallo step INTEGRAZIONE LLM solo `proplus/ci/` e `proplus/dist/`, non `proplus/strategia/`),
  `build` parte anche se è saltato; job `autoplay` solo con `[autoplay]` nel
  messaggio del commit di testa (`github.event.head_commit.message`) o run manuale. Le condizioni di
  `build` e `autoplay` controllano `needs.<job>.result` con `!cancelled()`: il `success()` implicito è
  falso se un job a monte è stato saltato (run 42466240207: build verde, autoplay saltato).
- Autoplay: timeout 30 minuti per partita, `--minuti 25` (le partite da 12 round durano 3-8 min).
- Prima dei test (release e `prepare` dell'autoplay) il passo "Download the Gradle distribution"
  ripete `./gradlew --version` fino a 5 volte: il wrapper ha un solo tentativo con timeout 10 s e la
  cache di Gradle è in sola lettura fuori dal branch di default (si scarica a ogni run). Run 42465326439
  fallita 2 volte così e 42465652478 5 volte su 5 (services.gradle.org: timeout e HTTP 504 dai runner,
  da fuori rispondeva) ⇒ lo stesso passo, solo nella run, riscrive in `gradle-wrapper.properties`
  `distributionUrl` verso `github.com/gradle/gradle-distributions/releases/download/v<ver>/` (dove
  services.gradle.org reindirizza, stesso zip) e `networkTimeout` a 60 s. Il file nel repo resta
  quello dell'upstream.
- Attenzione (step INTEGRAZIONE LLM): il prompt dello stratega e' un `.md` dentro le risorse di game-core
  (`prompt-stratega-v1.md`): per `paths-ignore: '**.md'` un commit che cambia SOLO il prompt non lancia la build ⇒
  cambiarlo insieme a codice o a `prezzi-stratega.json` (il dispatch manuale non funziona fuori da `main`).
- Commit raggruppati: 1-2 push per step, l'ultimo con `[autoplay]` nel messaggio; CLAUDE.md dentro
  l'ultimo commit, **niente push di sola documentazione**.
- La run #38 (42428388452, 4a6660e) è rimasta "queued" senza job e non si può annullare: ignorarla.

## Release Pro+ (GitHub Action)

`.github/workflows/proplus-release.yml` — su push a `proplus` (o manuale), con le regole di consumo sopra:
0. job `powershell-tests` (runner **windows-latest**, gate del job `build`, solo se cambia `proplus/`): esegue
   `proplus/ci/test-aggiorna.ps1`, che testa la logica di `aggiorna.ps1` con un server HTTP
   locale (`System.Net.HttpListener`) che simula la GitHub API + download (nessuna rete reale);
   `Start-MockServer` attende il server con ping ogni 250 ms fino a 90 s e riavvia il job (max 3)
   se termina prima di rispondere (step AUTOPLAY: una volta era fallito "Mock server non pronto");
1. test: `:game-core:test :ai:test :game-headed:test :proplus-autoplay:test` (smoke-testing escluso: scarica salvataggi
   esterni ed è lento; `./verify` escluso: include PMD/spotless/check custom non necessari qui);
2. scrive la versione (`set-game-headed-build-number`), `:game-headed:shadowJar`;
3. zip `TripleA-ProPlus.zip` = `TripleA-ProPlus.jar` + `avvia.bat` + `aggiorna.ps1` +
   `build-info.txt` + `LEGGIMI.txt` + `LEGGIMI-TEST.txt` (step STRATEGA LLM; `aggiorna.ps1` NON lo copia
   nell'aggiornamento automatico: arriva con il download manuale dello zip, `LEGGIMI.txt` lo cita) +
   `.triplea-root` (marcatore vuoto cercato da `ClientFileSystemHelper.getRootFolder()`);
4. sposta il tag `proplus-latest` sul commit e sostituisce l'asset nella release (prerelease);
5. job `autoplay` (dopo la release, workflow riutilizzabile, solo con `[autoplay]`): partite AI vs AI,
   vedi "Autoplay in CI".

Sorgenti dei file dello zip: `proplus/dist/{avvia.bat,aggiorna.ps1,LEGGIMI.txt,build-info.txt}`.
Placeholder `@VERSION@ @COMMIT@ @DATE@ @REPO@` sostituiti in CI in `LEGGIMI.txt` e
`build-info.txt`. CRLF applicato a `avvia.bat`, `aggiorna.ps1`, `LEGGIMI.txt`; `build-info.txt`
resta **LF** (letto da `avvia.bat` con `for /f`, che altrimenti lascerebbe un CR nei valori).

### Aggiornamento automatico (step 0bis)

- `avvia.bat` è un lanciatore sottile: a ogni avvio chiama `aggiorna.ps1` (Windows PowerShell
  5.1, nessun tool esterno), poi mostra la versione in uso (commit + data da `build-info.txt`)
  e avvia il jar con `-Xss1250K`.
- `aggiorna.ps1` interroga in **anonimo** `GET /repos/<repo>/releases/tags/proplus-latest`,
  confronta `asset.updated_at`/`id` con `version.txt` (stato locale, non nello zip). Primo avvio
  senza `version.txt`: confronto per commit (regex sul body della release vs `build-info.txt`).
  Se serve: scarica in `%TEMP%`, verifica (dimensione + zip valido + presenza jar), sostituisce
  **solo** i file noti (jar: copia in `.tmp`, poi `[IO.File]::Copy(tmp, jar, $true)` sopra il jar
  esistente + controllo dimensione, `.tmp` rimosso), riscrive `version.txt`.
  Qualsiasi errore di rete/API/zip ⇒ avviso + `exit 0` (fallback alla build locale).
- Self-update del lanciatore: `aggiorna.ps1` non sovrascrive a caldo `avvia.bat`/`aggiorna.ps1`
  (in uso); se cambiano li mette in `*.new` ed esce con **10**. `avvia.bat` genera uno script
  temporaneo in `%TEMP%` che attende la chiusura, applica i `*.new` e rilancia `avvia.bat`.
- Prima adozione: la build step-0 non ha `aggiorna.ps1`, quindi il primo passaggio richiede UN
  download manuale dello zip aggiornato; da lì in avanti è automatico.
- Invocazione: `avvia.bat` chiama `powershell.exe -NoProfile -ExecutionPolicy Bypass -File
  "%HERE%aggiorna.ps1" -InstallDir "%HERE%."` (il `.` evita che il `\` finale di `%HERE%` rompa la
  virgoletta). `aggiorna.ps1` ha comunque il fallback `Split-Path -Parent
  $MyInvocation.MyCommand.Path` e un `trap` di livello superiore: ogni errore imprevisto ⇒ avviso
  giallo + `exit 0`, mai un errore rosso.
- Hook solo-test (mai impostati per l'utente): `PROPLUS_TEST_NOLAUNCH=1` (avvia.bat salta pause,
  riavvio del lanciatore e Java), `PROPLUS_TEST_APIBASE` (aggiorna.ps1 usa quel server se `-ApiBase`
  non è passato).
- **Lezione 1 (bug 0bis-fix): testare sempre l'invocazione reale** (stesso eseguibile, stessi
  argomenti, working directory diversa, percorsi con spazi), non solo la logica con parametri
  comodi. Scenari 7-9 di `proplus/ci/test-aggiorna.ps1`.
- **Lezione 2 (bug 0bis-fix2): mai sostituire un file esistente per rinomina** (`Move-Item -Force`,
  `Rename-Item`, `move /y`) in Windows PowerShell 5.1 / cmd: se un altro processo (antivirus,
  indicizzatore) tiene aperto il file con condivisione Delete, la cancellazione resta "in sospeso",
  il nome resta occupato e la rinomina fallisce con "Cannot create a file when that file already
  exists". Usare copia con sovrascrittura (`[IO.File]::Copy(src, dst, $true)`, `copy /y`) + rimozione
  della sorgente. Non usare `[IO.File]::Replace(src, dst, $null)`: PowerShell converte `$null` in
  `""` ⇒ "The path is not of a legal form". Sul runner NTFS il problema NON si riproduce (la
  cancellazione libera subito il nome): serve un volume FAT32 (scenario 11) o equivalente.

Fatti verificati per avvia.bat / LEGGIMI:
- Installer ufficiale = install4j (`game-headed/build.install4j`), JRE Adoptium 25 incluso nella
  cartella `jre` dell'installazione (convenzione install4j), cartella default
  `C:\Program Files\TripleA`; unica opzione JVM aggiunta: `-Xss1250K` (nessun `-Xmx`).
- Dati utente condivisi con l'installazione ufficiale: `%USERPROFILE%\Documents\triplea` (o
  `%USERPROFILE%\triplea`) con `downloadedMaps`, `savedGames`, `savedGames\autoSave`;
  impostazioni in Java Preferences (registro HKCU\Software\JavaSoft\Prefs\games\strategy\...).

## Diario delle decisioni (dallo step 2bis)

Cartella `diario` accanto al jar (`ClientFileSystemHelper.getRootFolder()` = cartella con
`.triplea-root`, cioè `C:\...\TripleA-ProPlus\diario\`), una sottocartella per partita
`AAAA-MM-GG_hh-mm-ss_<nome mappa>` (anche caricare un salvataggio apre una cartella nuova). Tenute
le ultime 20 (`DiarySettings.MAX_GAMES`); si cancellano solo cartelle con quel formato di nome.
`aggiorna.ps1` tocca solo i file noti (jar, LEGGIMI, build-info, .triplea-root, *.new) e la sua
cartella temporanea in `%TEMP%`: la cartella `diario` non viene mai toccata (verificato sul codice,
nessuna modifica necessaria). On/off: casella in "Impostazioni Pro+" (Java Preferences, default on);
pulsante "Apri cartella diario" (`Desktop.open`). Sistema `proplus.diario.dir` = cartella alternativa
(test, benchmark). Bot headless: niente diario (salvo proprietà impostata).

Ciclo di un turno (perché i dati arrivano in quest'ordine): nella fase **acquisti** la Pro AI simula il
turno su una copia della partita: pianifica gli attacchi (`doCombatMove` in simulazione: è QUESTO il
piano poi eseguito) e poi compra. Nella fase **combattimento** il piano viene eseguito
(`doMove(storedCombatMoveMap)`); se non c'era un piano salvato, viene fatto lì. A fine
combattimento il diario guarda il tabellone reale (battaglie pendenti nel `BattleTracker`, unità
presenti) per sapere cosa è stato davvero eseguito; a inizio **movimento** (dopo le battaglie)
registra l'esito reale. Piani fatti in altre simulazioni (bid di Hard Beta, secondi piani nella
stessa fase acquisti) sono ignorati.

`diario.txt` (UTF-8, CRLF), per turno e nazione:
`Round N - <Nazione> (<alleanza>, <tipo AI>, rischio <livello>: soglie D/M) - <PU>` poi:
- Acquisti: totale, PU spesi, e per passo di `ProPurchaseAi` le unità aggiunte (motivo = passo:
  difesa territori minacciati, unità di terra per i territori prioritari, flotta, PU avanzati...;
  "upgrade" mostra anche le unità tolte con segno -).
- Attacchi eseguiti: win% stimata con le unità assegnate, soglia desiderata, win% massima, priorità
  (= `ProTerritory.getValue()`, il punteggio d'ordinamento) con la sua **quota VC** (step 2c; 0 per
  Hard), valore strategico
  (`findTerritoryAttackValue`: 3·produzione·(fabbrica+1) + 3·VC, meno costo per i neutrali) con la
  quota VC, attaccanti e difensori (senza infrastrutture).
- Attacchi pianificati ma non eseguiti (mossa rifiutata dal motore).
- Bombardamenti strategici.
- Attacchi scartati con motivo: `below_minimum` (win% max < soglia minima), `negative_value`,
  `defensive_stance`, `convoy_cant_hold`, `neutral_cant_hold`, `amphib_low_value`,
  `neutral_exposes_attackers`, `no_transports_left`, `not_enough_units`, `capital_defense`,
  `stage_*` (scartato senza motivo puntuale in quello stadio), `final_checks`.
  Dallo step 2d `units_not_worth` è diviso in `units_win_rarely`, `units_no_land_unit`,
  `units_neutral_cant_hold`, `units_negative_value` (con la formula e i numeri: TUV battaglia,
  valore territorio × win%, 2/3 × contrattacco, win% del contrattacco, TUV atteso, e per Pro+ perché
  le sue regole non lo tengono); dalle verifiche finali si distinguono `transports_exposed` (con i
  numeri), `transports_scrambled`, `landing_unfought_zone`, `landing_blocked_by_subs`. Attacchi
  tenuti da Pro+ che Hard scarterebbe: "tenuto da Pro+ ..." nella riga dell'attacco eseguito.
  JSON: `controllo_finale` (e `pro_plus`), `tolto_da`. Testi in `diario/Italian.REASONS`.
- Obiettivi principali (top 5 per priorità, quota VC, stato) e confronto top 10 con il turno
  precedente della stessa nazione (entrati/usciti con priorità prima/ora o motivo).
- NEUTRALI: neutrali tra i candidati (attaccati/scartati e perché) + neutrali con unità confinanti con
  terre della nazione mai considerati. "Neutrale" = `ProUtils.isNeutralLand` oppure proprietario
  fuori dalle alleanze principali (Europe 1940: Neutral_True/Axis/Allies).
- Esito reale: stimata → VITTORIA/SCONFITTA/RITIRATA/NON RIUSCITO, attaccanti e difensori prima/dopo,
  TUV swing stimato vs reale, totale "vinte X, attese Y (somma win%)".
- Tempo AI per fase e "di cui diario" (costo del diario misurato nel diario stesso).

Campo JSON `priorita_vc` (eventi `attacco` e `obiettivi.top`) = quota VC della priorità.

Dallo step 3a (Pro+ con piano): dopo l'intestazione del turno, "Stato maggiore <alleanza>: piano X
(fissato al round N | non ancora fissato), fase Rx", riga "Fronti -> rischio effettivo" (modificatore,
livello, soglie), obiettivi del piano per la nazione con peso, ruolo. Per ogni attacco tag
"[fronte F, rischio L, OBIETTIVO DEL PIANO]" e "quota piano" nella priorità; regola "obiettivo del
piano" al posto di "VC/obiettivo" nei testi. JSON: `inizio_turno.piano` {alleanza, id, nome,
round_inizio, fase, fronti{modificatore, rischio_livello, rischio, soglie}, obiettivi};
`attacco.fronte`, `rischio_effettivo`, `obiettivo_piano`, `priorita_piano`, `soglia_desiderata`/
`soglia_minima` ora del bersaglio; `controllo_finale.pro_plus.regola_obiettivo` = `piano` |
`vc_obiettivo_nazionale`. Senza file: riga "Stato maggiore: nessun piano".

`decisioni.jsonl`: una riga JSON per evento, campi comuni `round`, `nazione` (nome XML), `ai`,
`fase` (purchase/combat/noncombat/place), `evento`: `inizio_partita`, `inizio_turno` (alleanza,
rischio, soglie, low_luck, pu), `acquisto` (passo, motivo, unita), `acquisti_totale`, `attacco`
(territorio, proprietario, neutrale, mare, stato eseguito/non_eseguito/scartato/candidato,
motivo_codice, win_stimata, win_max, soglie, priorita, valore{totale, produzione, victory_city,
neutrale}, tuv_swing_stimato, anfibio, logoramento, tenibile, unita_attaccanti, difensori),
`obiettivi` (top 10, entrati, usciti), `neutrali_non_considerati`, `esito_battaglia` (win_stimata,
esito, vinta, attaccanti/difensori prima/dopo, tuv_swing_stimato/reale), `fine_turno` (ms per fase,
ms_diario), `errore_diario`.

Debug con un salvataggio: Matteo manda la cartella della partita del diario + un `.tsvg` dello stesso
momento (salvataggio manuale, oppure `savedGames\autoSave\autosave_round_odd/even.tsvg` = inizio
dell'ultimo round dispari/pari, `autosaveBefore<Delegate>`/`autosaveAfter<Delegate>`). Il diario dice
round, nazione e piano; caricando il `.tsvg` (stesso round) si ricrea la situazione e con il log AI
(Debug > Show Logs) si ripete la scelta. Le win% sono simulazioni: rigiocando cambiano di qualche
punto (dadi della simulazione non fissati).

## Stato maggiore e piani (dallo step 3a)

Tre livelli: **stato maggiore** (uno per alleanza: piano, fasi, rischio per fronte, obiettivi, ruoli)
→ **nazione** (applica il piano nel suo turno) → **tattica** (ProAi con `ProPlusTuning`, che riceve
rischio effettivo e obiettivi per bersaglio).
- File: `proplus/strategia/indice.json` mappa il nome del gioco (`<info name>` dell'XML,
  `GameData.getGameName()`) al file della mappa. Mappa senza file ⇒ nessun piano, Pro+ = step 2d,
  avviso `[Pro+] Nessun file di strategia` nel log AI. Avvisi una volta per gioco: nomi del file che
  non sono territori della mappa, territori in nessun fronte (⇒ fronte "Altro", modificatore 0;
  Europe 1940: Americhe, India e dintorni, territori fittizi `GermanyWar*`).
- Schema per piano: `id`, `nome`, `descrizione`, `fasi` [`da_round`, `a_round` (assente = fino a
  fine partita), `fronti` {fronte: -1/0/+1, assente = 0}, `obiettivi` [{`territorio` | `flotta`
  (zone di mare con navi di quella nazione), `peso`, `nazioni` opzionale}]], `ruoli` {nazione:
  compito}, `tappe` e `firma` (step 3c, vedi "Avanzamento del piano e lettura del nemico"),
  `sperimentale` (step 3c: "(sperimentale)" nel pannello, mai scelto da "Automatico"; B Sea Lion),
  `punti_critici` [{`descrizione`, `tipo` (`territorio` | `unita` | `flotta` | `stack_avanzato`),
  `territori`, `zone`, `unita`, `classi`, `fronte`, `nazione`, `da_round`, `a_round`}] (step 3d-1:
  bersagli concreti per il nemico del piano), `subentri` [id] e `contrasta` [id nemici] (step
  3d-1), `contromosse` (default true; N false), `logistica` (step 3b, vedi "Logistica del piano").
  Usati: `fasi` (rischio, obiettivi), `logistica`, dallo step 3d-1 `tappe`/`firma` (lettura e stato
  che decidono postura e cambio), `punti_critici`, `subentri`, `contrasta`; `ruoli` appare nel
  diario. Radice del file: `stato_maggiore` (numeri dello step 3d-1, vedi sotto).
- Fronti Europe 1940: Ovest, Est, Mediterraneo-Africa, Mari (`zone_di_mare: true` = tutte le zone
  di mare), Altro. Piani: Asse A Barbarossa (Automatico), B Sea Lion, C Finta Sea Lion,
  D Sud/Mediterraneo, N Neutro (tutti 0, nessun obiettivo, nessuna logistica: per confronti); B
  dal R4 = fase R3+ di Barbarossa (step 3b); Alleati 1 Germania prima
  (Automatico; "Est −1 fino al R4 poi 0" interpretato come R1-3 −1, R4+ 0, obiettivi di sbarco dal
  R4), 2 Italia prima, 3 Pressione economica (tutti 0).
- Persistenza (solo `String` JDK ⇒ salvataggio apribile dalla TripleA ufficiale):
  `"Pro+ piano: <alleanza>"` = id scelto o `auto`; `"Pro+ stato maggiore: <alleanza>"` =
  `{"piano":"A","round_inizio":1,"storico":[]}`. Il piano si **fissa** (`StatoMaggiore.fix`) al
  primo turno Pro+ dell'alleanza (`ProPlusAi.logPhase`, sui dati reali): il pannello mostra la
  tendina bloccata "fissato al round N". Dallo step 3d-1 lo stato maggiore può **cambiarlo** a
  inizio round (`StatoMaggiore.cambia`): `piano` = nuovo piano, `cambi` [{round, da, a, motivo}]
  (assente finché non ce ne sono). `storico` = per round (avanzamento, lettura, dallo step 3d-1
  `piano` in vigore e `stato_strategico`). Fase = round di gioco assoluto (non relativo a
  `round_inizio` né al round del cambio).
- Rischio effettivo di un attacco = cursore dell'alleanza + modificatore della fase per il fronte
  del bersaglio, limitato a -1..+1 e a 1..5 (`RiskLevel.withModifier`). Usato per: soglie
  desiderata/minima per bersaglio (`ProTuning.targetAttackWinPercentage`/`targetAttackMinWin…`,
  letti da `ProData.getAttackWinPercentage(Territory)`), regola "rischio" e regola "obiettivo"
  dello step 2d (`ProPlusTuning.riskLevel(proData, territorio)`). I punti del combat move che
  cercano "l'attacco più sotto la soglia" partono da `ProData.getAttackWinPercentageCeiling()`
  (= la soglia del fronte più prudente) e confrontano ogni bersaglio con la sua soglia
  (`ProCombatMoveAi.belowAttackTarget`); per Hard identico (una sola soglia).
  `ProData.getAttackWinPercentage()` senza bersaglio resta il livello del cursore (diario/log).
- Obiettivi: bonus di priorità = peso dell'obiettivo (il massimo se più obiettivi coincidono)
  sommato come il bonus VC, prima dei moltiplicatori (capitale ×5, vicino alla mia capitale ×3);
  mai per neutrali; escluso dal controllo "postura difensiva" come la quota VC. La regola fissa
  "VC/obiettivo nazionale" dello step 2d è **sostituita** da "obiettivo del piano attivo" (anche
  zone di mare per gli obiettivi `flotta`), con i limiti TUV del livello effettivo del fronte.
  Senza file di strategia resta la regola dello step 2d.
- Peso VC di priorità dello step 2c: **invariato a 10** (vedi report step 3a).
- Soglia desiderata degli obiettivi (step 3b): per un bersaglio che è obiettivo del piano attivo
  (territorio o zona di mare `flotta`, mai neutrali) la desiderata = max(desiderata del livello
  del fronte, desiderata del livello base del cursore); la minima resta quella del fronte
  (`ProPlusTuning.desiredWinPercentage`, usata anche dalla regola "non conviene" dello step 2d).
  Il fronte decide SE tentare l'obiettivo, non con quante poche unità.
- Fasi e round: la fase è scelta sul round di gioco assoluto; "Est −1 fino al R4" = round 1-3
  (confermato da Matteo).

### Logistica del piano (step 3b)

Nel file di strategia: `categorie` {nome: [tipi di unità in ordine di rotazione]} e per piano
`logistica` {nazione: [{`da_round`, `a_round`, `acquisti`: {`mix` {categoria: %}, `obbligati`
[{`categoria`, `minimo`}]}, `piazzamento` [territori/zone], `ammassamento` {`fronte`,
`territori`, `forza`}}]}. Intervalli di round **propri** della logistica (non le `fasi` del
combattimento: es. Barbarossa acquisti R1-3/R4+, fasi R1-2/R3+). Mix > 100% o categoria ignota ⇒
file rifiutato; unità ignote ⇒ avviso nel log. Nazione/round senza logistica (Francia, piano N,
Italia in B) ⇒ acquisti e movimenti di Hard.
- **Acquisti** (`ProPurchaseAi.purchase`): dopo `defend_land` (difesa dei territori minacciati,
  capitale compresa) e il calcolo del valore strategico dei territori di piazzamento, se
  `tuning.purchaseOrders(proData)` c'è, `ProPlanPurchase` spende i PU restanti: prima gli
  obbligati, poi (base = PU restanti − obbligati fuori dal mix) una unità alla volta nella
  categoria più lontana dal suo obiettivo, se un'unità ci sta (costo ≤ 2 × quota mancante) ed è
  piazzabile; tipi della categoria a rotazione. Poi la pipeline di Hard continua con gli avanzi
  (AA, terra, difesa navale, fabbriche, mare, avanzi, upgrade — l'upgrade può sostituire unità
  del piano). Passo del diario `plan`.
- **Piazzamento** delle unità del piano: terra/aerei in territori di terra tenibili, navi prima in
  zone che il nemico non può attaccare con più TUV di quanto le difende (navi alleate + piazzate);
  poi territori di `piazzamento` in ordine (anche la fabbrica di una zona di mare), poi vicinanza
  ai territori di raccolta, poi valore strategico. Le unità di Hard (difesa ecc.) non cambiano.
- **Ammassamento** (`ProNonCombatMoveAi.doNonCombatMove`): dopo `findTerritoryValues`/
  `findSeaTerritoryValues`, `ProStaging.apply` aggiunge a ogni destinazione `forza × scala /
  (1 + distanza)` (distanza dalla raccolta più vicina via terra per i territori, via mare per le
  zone; max 8; scala = valore massimo delle destinazioni di quel tipo, min 1). I movimenti di
  difesa (`moveUnitsToDefendTerritories`) sono già fatti e non leggono questi valori; li leggono
  `moveUnitsToBestTerritories` (terra, mare, trasporti) e il ciclo "difesa della capitale" (×10
  vicino alla capitale se serve). Non guida gli aerei (logica "atterraggio sicuro" di Hard).
- Diario: dopo gli acquisti "Mix del piano (...)": per categoria obiettivo %/PU, comprato dal piano,
  reale nel turno (tutte le unità del turno, prima categoria del mix che le contiene) + "fuori dal
  mix", obbligati mancanti, piazzamento. Nel movimento "Ammassamento (...)": unità mosse,
  avvicinate/stessa distanza/allontanate, distanza media prima→dopo, destinazioni con fronte,
  distanza e bonus, ferme, "Perche'". JSON: `acquisti_piano`, `ammassamento`.
- Cache: `ProPlusTuning.plan` per (GameData, giocatore, round); il livello del cursore è letto a
  ogni uso. `ProPlusAi` svuota la cache dopo aver fissato il piano.
- Step 3b-bis: `quota_minima_piano` (campo della voce di logistica, % dei PU del turno riservata al
  piano) e `ammassamento.aerei` (true = anche gli aerei atterrano verso la raccolta). Categoria
  `scorta` = [carrier, destroyer] (portaerei se i PU bastano, altrimenti cacciatorpediniere).

### Guarnigione della capitale e quota del piano (step 3b-bis)

- `ProTuning.capitalGuardThreshold` (default vuoto = Hard; Pro+ `ProPlusTuning.CAPITAL_GUARD_THRESHOLD`
  = 25, sempre attiva, con o senza piano). `ai/pro/ProCapitalGuard`: alla fine di
  `ProNonCombatMoveAi.doNonCombatMove` (dopo il ciclo "difesa della capitale" di Hard, prima delle
  mosse) per ogni capitale propria calcola la win% del massimo attacco nemico (stesse unità nemiche
  massime che usa la difesa di Hard: **solo nazioni già in guerra**) contro i difensori dopo le mosse
  (unità assegnate, ferme, piazzamenti del turno). Sopra soglia: trattiene le unità che stavano
  uscendo dalla capitale, poi riporta unità di terra (più economiche prima) e aerei che possono
  arrivarci, una alla volta (max 40 calcoli), escluse quelle su trasporti. Se anche con tutte resta
  ≥ 90% (`HOPELESS`) non cambia nulla. Acquisti: la difesa di Hard (`defend_land`) viene già prima
  del mix e per la capitale punta sotto il 10%: nessun passo nuovo.
- Quota: `ProPurchaseOrders.minimumShare`; in `ProPurchaseAi.purchase`, se > 0,
  `purchaseDefendersWithinPlanShare`: prima i territori minacciati con fabbrica o capitale e win%
  nemica (prima dell'acquisto) > soglia guarnigione, senza tetto; poi gli altri con al massimo
  `PU iniziali × (100 − quota)%` meno quanto già speso (PU accantonati con
  `ProResourceTracker.reserve/release`). I territori di piazzamento di terra hanno tutti una
  fabbrica, quindi il tetto vale per quelli con rischio ≤ 25%.
- Aerei (`ProStagingOrders.air`): nel ciclo "aerei nel territorio sicuro con più opzioni d'attacco" di
  `moveUnitsToBestTerritories`, tra i territori sicuri vince valore aereo di Hard + forza × miglior
  valore aereo / (1 + distanza in volo dalla raccolta di terra); parità ⇒ scelta di Hard.
- Diario: "Capitale X: rischio stimato A% -> B% (soglia 25%), guarnigione N -> M unita' (trattenute
  ...; riportate ... da ...)" nel movimento; "Quota del piano: almeno Q% di P PU al piano (difesa
  urgente fino a T PU): difesa D PU, al piano R PU" + righe "difesa senza tetto" / "difesa nel
  tetto" negli acquisti; "aerei verso la raccolta" nell'ammassamento. JSON `capitale`,
  `quota_piano`, `ammassamento_aerei`.

### Politica, linea del fronte, presidi, imbarco, obiettivi critici (step 3b-ter)

- **Politica**: `fasi[].dichiarazioni` [{`da`, `a`, `dal_round`}] (unione di tutte le fasi del piano,
  `Piano.dichiarazione`). `ProTuning.warDecision(proData, nemico)` → `ProWarDecision` (HARD default;
  FORBIDDEN / DECLARE). `ProPoliticsAi.politicalActions`: le azioni di guerra verso un nemico
  FORBIDDEN sono tolte, DECLARE è eseguita senza il tiro casuale di Hard; nemici non nominati dal
  piano = regola casuale di Hard (anche il ramo "guerra ai neutrali" resta solo se Hard non aveva
  opzioni contro nemici). Pronta (`Staging.readiness`) = TUV di terra propria sui territori di raccolta
  del round (punti del file) ≥ TUV di terra del nemico nei territori confinanti; senza ammassamento =
  pronta. Dati: A dal R3 (variante A1 = mettere 2), B/C/D dal R4; Germania e Italia verso l'URSS.
  Diario: "Politica: guerra a URSS vietata prima del round 3 ..." / "dichiarata: ..., ammassamento
  X TUV in ... contro Y TUV nemici confinanti" / "rinviata: ..." (JSON `politica`), scritta in testa
  agli acquisti del turno (la fase politica viene prima dell'apertura del turno nel diario).
- **Obiettivi critici**: `obiettivi[].critico` (France R1, capitali nemiche: Russia, United Kingdom,
  Southern Italy, ...) ⇒ desiderata ≥ `ProPlusTuning.CRITICAL_OBJECTIVE_DESIRED` = 80 con qualunque
  cursore (la minima resta del fronte).
- **Raccolta**: `ammassamento.modo` = `linea_del_fronte` ⇒ ogni turno `Staging.frontLine`: territori
  di terra propri del fronte confinanti con terra di un nemico in guerra delle alleanze principali
  (non neutrali), peso 0.5 + 0.5/(1 + distanza dall'obiettivo del piano più vicino); senza linea
  (non ancora in guerra) ripiego sui `territori` del file. `ammassamento.peso` + `altre_raccolte`
  [{fronte, peso, territori, modo}]: peso di ogni territorio × peso del gruppo / peso massimo.
  `ProStagingOrders.weights`; `ProStaging` e gli aerei usano il miglior peso/(1 + distanza).
- **Presidio**: `presidio_minimo` {territori, unita} ⇒ `ProTuning.minimumGarrisons`;
  `ProCapitalGuard.minimumGarrisons` dopo la guarnigione della capitale: unità di terra più economiche
  che possono arrivarci, mai prese da una capitale o da un altro presidio sotto il minimo. Diario
  "Presidio X: minimo N unita' di terra, a -> b (portate: ...)".
- **Imbarco**: `imbarco` [territorio, zona] ⇒ se nessun territorio di raccolta è raggiungibile via
  terra **su terre proprie/alleate** dalla capitale (`Staging.isOverseas`), i punti d'imbarco entrano
  nella raccolta (peso 1); se i trasporti propri entro 2 zone trasportano meno delle unità di terra
  in attesa (sull'imbarco e confinanti; minimo 2) ⇒ +1 trasporto obbligato (categoria `trasporti`,
  etichetta "+ trasporto per l'imbarco").
- **Quote**: Germania 50%, Italia 40% in tutti i piani (oltre a USA 70%, UK 40%).
- Russi: raccolta `linea_del_fronte` (Est) in tutti i piani alleati, ripiego "Russia".

### Minaccia reale (step 3c)

Principio (deciso da Matteo): un territorio, capitali comprese, si presidia o rinforza **solo se può
essere attaccato prima del prossimo turno della nazione** da unità che possono arrivarci davvero.
- **Causa delle difese inutili** (verificata sul banco, R1 USA): la stima degli attacchi nemici di
  Hard (`ProTerritoryManager.findEnemyAttackOptions`) prende come nemici **tutti i giocatori non
  alleati** (`ProUtils.getEnemyPlayersInTurnOrder`) e li muove ignorando i rapporti
  (`isIgnoringRelationships = true`). In Europe 1940 USA e Regno Unito sono in "Neutrality" fino
  all'entrata in guerra degli USA ⇒ per gli USA le unità britanniche in Ontario/Quebec + bombardiere
  UK "attaccano" Central United States (rischio 100% con la sola fabbrica: la simulazione del turno
  ha già spostato via le unità) e per il Regno Unito le unità USA "attaccano" il Quebec. Trasporti
  e aerei erano contati correttamente (aerei: atterraggio controllato; trasporti: raggio e carico).
- `ProTuning.realEnemies(proData, player)` (default vuoto = Hard: tutti i non alleati). Pro+
  (`ProPlusTuning`, cache per dati/giocatore/round/step; con o senza piano) usa
  `proplus/MinacciaReale.nemici`: nemici **in guerra**; nemici a cui il piano fa dichiarare guerra
  dalla nazione stessa entro il prossimo round (`dichiarazioni` con `da` = la nazione e `dal_round` ≤
  round+1: la dichiarazione avviene a inizio del prossimo turno e le unità lasciate ora sono quelle
  che il nemico trova; es. Germania R2 con Barbarossa ⇒ URSS conta); nemici che **possono
  dichiararci guerra adesso** secondo la mappa (azione politica di un giocatore non alleato, condizioni
  vere, tentativi rimasti, che mette in guerra lui e la nazione; condizioni testate con
  `ProDummyDelegateBridge`; es. per gli USA la Germania conta sempre, per la Germania l'URSS conta
  dal round 4 in Europe 1940). Il filtro è applicato in `findEnemyAttackOptions` (gli
  altri usi delle unità nemiche — valore dei territori, bersagli — non cambiano) ⇒ vale per tutto
  ciò che usa la stima: difesa negli acquisti (`defend_land`), eccezioni alla quota del piano,
  guarnigione della capitale, movimenti di difesa del non-combattimento, contrattacchi stimati nel
  combattimento.
- Raggiungibilità: resta il modello di Hard (terra per movimento, sbarchi da trasporti in raggio
  con unità caricabili, aerei nel raggio con atterraggio). **Produzione nemica non contata**: le unità
  che il nemico piazza nel suo turno non possono attaccare prima del mio prossimo turno (scelta
  motivata nel report dello step 3c).
- **Presidi** (`presidio_minimo`, step 3b-ter): `ProTuning.garrisonNeeded` (default sì); Pro+ solo
  se la stima ha unità nemiche **sbarcabili** su quel territorio (`getMaxAmphibUnits` della stima
  filtrata) ⇒ presidio solo con trasporti nemici in raggio e unità da caricare. Limite noto del
  modello di Hard: un trasporto non passa per zone con navi nemiche (le mie): la flotta tedesca in
  110 SZ "protegge" Normandy/Holland Belgium dagli sbarchi britannici anche se l'UK potrebbe
  attaccarla prima di sbarcare.
- Diario: negli acquisti "difendo X: minaccia reale da <nazione> (<perché>): <unità>" per ogni
  territorio dove la difesa ha comprato, poi "PU risparmiati sulla difesa: N (stima: difesa di Hard
  per K territori minacciati solo da nazioni che non possono attaccare prima del prossimo turno)".
  Stima (`ProPurchaseAi.reportRealThreatDefense`, solo diario, calcolata sempre per Pro+ così le
  decisioni non dipendono dal diario on/off): seconda stima con tutti i non alleati
  (`ProTerritoryManager.populateEnemyAttackOptionsOfEveryEnemy`); per ogni territorio di
  piazzamento che il test di Hard trova in pericolo solo così, la fanteria/unità di terra più
  economica, una alla volta (max produzione della fabbrica, max 10), finché tiene come vuole Hard;
  limite ai PU del turno. Movimento: "difendo X: ..." sotto la riga della capitale quando la
  guarnigione cambia, "difendo X: ... (sbarco)" sotto ogni presidio, "Presidi non necessari (nessuno
  sbarco nemico possibile prima del prossimo turno): N". JSON `difesa_minaccia_reale`
  {difesi, pu_risparmiati, territori_non_minacciati}, `presidi_non_necessari`, `presidio.minaccia`.
- Codice: `ProThreat` (unità nemiche per nazione + perché), `ProCapitalGuard.Result.threat`,
  `GarrisonResult.threat`, hook `ProDecisionRecorder.realThreatDefense` / `garrisonsNotNeeded`.

### Avanzamento del piano e lettura del nemico (step 3c, solo osservazione)

Nessuna decisione dell'AI legge questi dati. `strategia/Valutazione.inizioRound`, chiamata in
`ProPlusAi.logPhase` al primo turno Pro+ di ogni round dell'alleanza (le altre nazioni trovano la
voce già scritta), aggiunge una voce a `storico` di `"Pro+ stato maggiore: <alleanza>"`
(`StatoMaggiore.aggiungiStorico`) e scrive nel diario un blocco "Stato maggiore <alleanza> - inizio
round N (piano X)" prima del turno della prima nazione (`DiaryRecorder.allianceRound`; JSON
`stato_maggiore_round` = la voce dello storico).
- **Tappe** (`tappe` [{`territorio` | `territori` + `richiesti` `tutti` (default) / `uno`, `nome`
  opzionale, `entro_round`}]): raggiunta (territori dell'alleanza ora, o raggiunta a un inizio round
  precedente: resta raggiunta) / in tempo / in ritardo (round superato e non raggiunta). Dati: A France
  R1, Egypt R4, Novgorod R6, Russia R9; B United Kingdom R3; C come A + 1 round (France R2 compresa,
  alla lettera); D Egypt R3, Gibraltar R3, Trans-Jordan R4, Caucasus R7; Alleati 1 "prima zona di
  sbarco" (uno tra Normandy Bordeaux, Norway, Holland Belgium) R5, France R8, Germany R11; 2
  Libya+Tobruk R5, Southern Italy R7, Northern Italy R9; N e 3 nessuna.
- **Indicatori**: reddito dell'alleanza (somma `ProUtils.getPlayerProduction`, solo produzione dei
  territori) ora, al R1 (prima voce dello storico) e del nemico; bilancio TUV cumulato = TUV nemico
  distrutto − TUV perso in tutte le battaglie (`BattleRecordsList`, per attaccante; il difensore è
  considerato dell'altra parte: attacchi a neutrali contano come perdite nemiche).
- **Stato**: IN CRISI se ≥ 2 tappe in ritardo e reddito in calo in ciascuno degli ultimi 2 round;
  IN RITARDO se ≥ 1 tappa in ritardo o reddito in calo da 2 round; altrimenti IN LINEA.
- **Lettura del nemico** (dallo step 3c-bis **evidenza cumulata**, sotto): per ogni piano nemico con
  `firma` (N escluso): punteggio = media pesata dei valori **ricordati** degli indizi; probabilità ∝
  punteggio² + 0.05 (`EPSILON`), normalizzate (l'`INERZIA` 0.5 sulle probabilità dello step 3c è
  stata tolta: la memoria è sugli indizi). Indizio (`firma`):
  {`indizio`, `tipo`, `nazioni`, `fronte`, `territori`/`zone`, `unita`/`classi`, `da`, `a`, `peso`,
  `da_round`, `a_round`}; valore = rampa lineare da `da` (0) ad `a` (1), `a < da` = più basso è più
  forte. Tipi: `quota_tuv_fronte` (quota del TUV di terra delle nazioni sul fronte), `quota_acquisti`
  (quota dei PU degli ultimi 2 acquisti delle nazioni, dalla **cronologia della partita**: eventi
  dei passi `...Purchase` con le unità; nessun acquisto ancora ⇒ indizio non valutato),
  `unita_in` (unità nei territori/zone, nessuno = ovunque). Classi: terra, aerei, navi,
  navi_da_guerra, trasporti. Pesi e rampe iniziali (scelti, non tarati) nel file. Indizi principali
  = i 3 con peso × valore più alti. Con avversario Pro+ (piano fissato nelle proprietà) "(piano
  reale avversario: X - lettura corretta si'/no)", corretta = il piano più probabile è quello vero.
- Testi: "Avanzamento: <stato> - tappe: ...; reddito N PU (R1 .., nemico ..), bilancio TUV ±N
  (nemico -.., noi -..)" e "Lettura del nemico: <piano> 55%, ... - indizi principali: ...".

#### Evidenza cumulata e indizi nuovi (step 3c-bis, solo osservazione)

- **Memoria** (`Valutazione.remember`, salvata nello storico: `lettura.memoria` {piano: {indizio:
  valore}}; il nome dell'indizio deve essere unico nel piano): indizio di stato m = 0.6 × m_prima +
  0.4 × valore del round (`MEMORIA`); indizio evento (`attacchi` senza `altrove`) m = max(valore,
  0.75 × m_prima) (`MEMORIA_EVENTI`: una battaglia vista una volta pesa 1, 0.75, 0.56...). Indizio
  non misurabile nel round o fuori da `da_round`/`a_round` ⇒ resta il valore ricordato (es. "guerra
  all'URSS al R3" misurato solo al R3 conta per tutta la partita). Prima misura ⇒ m = valore. JSON
  per indizio: `misura`, `valore_round`, `valore` (ricordato), `peso`.
- **Tipi nuovi** (`Strategia.Firma`): `piazzamenti` (TUV piazzato dalle nazioni negli ultimi 2 passi
  `...Place` della cronologia, eventi con `PlacementDescription`; quota in `territori` sul totale o su
  `territori`+`altrove`; niente piazzato ⇒ non valutato), `attacchi` (territori di `territori` con una
  battaglia delle nazioni come attaccante nel round o nel precedente, contro `contro` se indicato,
  da `BattleRecordsList` con `BattleRecords.getWereThereBattlesInTerritoriesMatching`), `in_guerra`
  (1 se una delle nazioni è in guerra con una di `contro`). Campo `altrove` (o `zone_altrove`) per
  `unita_in`/`piazzamenti`/`attacchi` ⇒ la misura è la quota in `territori` rispetto a `territori` +
  `altrove` (nessuna unità/battaglia in entrambi ⇒ non valutato): così lo stesso fatto è a favore
  di un piano e contro l'altro (rampe speculari). Classe `trasporti_carichi` (trasporti con unità a
  bordo, contati nel loro territorio).
- **Indizi e pesi** (scelti, non tarati; rampa da→a; "q" = quota con `altrove`):

  | Piano | Indizio | Tipo | Rampa | Peso |
  |---|---|---|---|---|
  | 1 | piazzamenti UK in Union of South Africa/71 SZ (q vs United Kingdom/109/110) bassi | piazzamenti | 0.3→0 | 3 |
  | 1 | navi UK in 96/97/98 (q vs 109-112) basse | unita_in | 0.5→0.15 | 2 |
  | 1 | attacchi di British/Americans/French su territori italiani (q vs costa tedesca: Normandy Bordeaux, Holland Belgium, Denmark, Norway, Western Germany) bassi | attacchi | 0.5→0.1 | 3 |
  | 1 | navi USA in 91/92 (q vs 109/110) basse | unita_in | 0.5→0.1 | 3 |
  | 1 | trasporti carichi UK+USA nel Mediterraneo 91-99 (q vs 106/109-112/119) bassi | unita_in | 0.5→0.1 | 2 |
  | 1 | trasporti UK in 109/110/111/119 (q vs 71/81/91-99) | unita_in | 0.5→0.9 | 2 |
  | 1, 2 | acquisti USA navali | quota_acquisti | 0.3→0.6 | 1 |
  | 2 | piazzamenti UK in Sud Africa (q) | piazzamenti | 0.1→0.5 | 3 |
  | 2 | navi UK in 96/97/98 (q) | unita_in | 0.5→0.85 | 2 |
  | 2 | attacco UK alla flotta italiana in 95/96/97 (letture R1-R3) | attacchi (evento) | 0→1 | 2 |
  | 2 | attacchi alleati su territori italiani (Libya, Tobruk, Ethiopia, Italian Somaliland, Sicily, Sardinia, Southern/Northern Italy, Albania) (q) | attacchi | 0.5→0.9 | 3 |
  | 2 | navi USA in 91/92 (q) | unita_in | 0.5→0.9 | 3 |
  | 2 | trasporti carichi UK+USA nel Mediterraneo (q) | unita_in | 0.5→0.9 | 2 |
  | 2 | unità di terra UK in Egypt/Alexandria/Trans-Jordan/Sudan | unita_in | 5→10 | 1 (era 3) |
  | 3 | bombardieri negli acquisti UK+USA | quota_acquisti | 0.1→0.35 | 4 |
  | A | TUV di terra tedesco a Est | quota_tuv_fronte | 0.25→0.55 | 3 |
  | A | Germania in guerra con l'URSS al R3 (misurato solo al R3) | in_guerra | 0→1 | 3 |
  | A | poche unità di terra tedesche al sud (Southern Italy, Sicily, Sardinia, Albania, Greece, Bulgaria, Libya, Tobruk, Tunisia, Algeria, Morocco, Egypt, Alexandria, Trans-Jordan) | unita_in | 3→0 | 2 |
  | A | acquisti tedeschi di terra / pochi trasporti tedeschi | quota_acquisti / unita_in | 0.6→0.85 / 3→1 | 1 + 1 (erano 2 + 2) |
  | B, C | indizi dello step 3c + nessuna guerra all'URSS al R3 | in_guerra | 1→0 | 1 |
  | D | unità di terra tedesche al sud (stessa lista) | unita_in | 0→4 | 4 |
  | D | aerei tedeschi al sud (peso basso: atterrano e ripartono) | unita_in | 0→4 | 1 |
  | D | attacchi tedeschi nel Mediterraneo (Egypt, Alexandria, Malta, Greece, Gibraltar, Trans-Jordan, Crete, Cyprus, 92-99 SZ) | attacchi (evento) | 0→1 | 3 |
  | D | attacchi di Germania/Italia a Malta, Greece, Gibraltar | attacchi (evento) | 0→1 | 2 |
  | D | nessuna guerra all'URSS al R3 (A la dichiara al R3, B/C/D dal R4) | in_guerra | 1→0 | 3 |
  | D | ammassamento tedesco a Est basso | quota_tuv_fronte | 0.35→0.15 | 3 |
  | D | trasporti italiani negli acquisti / carichi in 93-99 | quota_acquisti / unita_in | 0.15→0.35 / 0→2 | 1 + 1 |

  Tolti: D "unità o aerei tedeschi in Italia/Africa" (peso 4, aerei inclusi ⇒ oscillava), D "TUV di
  terra dell'Asse nel Mediterraneo" (crollava con le perdite italiane), 1 "flotta USA verso l'Atlantico
  orientale" e "trasporti UK attorno al Regno Unito" in conteggio assoluto, 2 "marina alleata nel
  Mediterraneo" (sostituiti dalle quote). Northern Italy escluso dalla lista "sud": al R1 la Germania
  in piano A vi parcheggia unità (logica di Hard) ⇒ falso indizio D.

## Operazioni anfibie (step OPERAZIONI ANFIBIE, solo Pro+)

Hard decide gli sbarchi turno per turno; Pro+ con un piano che ha `operazioni_anfibie` pianifica
porto → zona di raccolta → bersaglio. Hard identica (nessun piano ⇒ nessuna operazione; hook di
default vuoti), piano N senza operazioni.
- **Dati** (`operazioni_anfibie` del piano, `Strategia.Operazione`): `nome`, `nazioni` (truppe che
  sbarcano), `vettori` (nazioni dei trasporti, default = `nazioni`), `da_round`/`a_round`, `porti`
  [{territorio, zona}] dalla retrovia al fronte, `raccolta` (zone dove la flotta carica aspetta),
  `bersagli` in ordine, `trasporti` per ondata, `scorta_minima` (navi da guerra), `peso`, `critico`.
  Europe 1940 (verificati sull'XML; 101→110 = 4 zone = 2 turni; Norway confina solo con 112/113/125/
  126; Morocco/Algeria/Tunisia sono **francesi (alleati)** a inizio partita):
  - 1: "Overlord USA" (Americans dal R3, porti Eastern United States/101, United Kingdom/110 e /109,
    raccolta 110/109, bersagli Normandy Bordeaux, Holland Belgium, Norway, 4 trasporti, scorta 2,
    peso 15); "Overlord UK" (British dal R2, porti United Kingdom/110 e /109, raccolta 110, stessi
    bersagli, 3 trasporti).
  - 2: "Torch" (Americans dal R3, porto Eastern United States/101, raccolta 91/92, bersagli Morocco,
    Algeria, Tunisia, Sicily, Southern Italy); "Rinforzi Egitto" (British dal R1, porto Union of South
    Africa/71, raccolta 81 (Mar Rosso, confina con Egypt), bersagli Egypt, Tobruk, Libya).
  - D: "Afrika Korps" (nazioni Germans + Italians, vettori Italians, porti Southern Italy/97 e /95,
    Northern Italy/97, raccolta 96, bersagli Libya, Tobruk, Egypt, 4 trasporti, scorta 1). Regola della
    mappa verificata nel codice (`MoveValidator`, `TransportTracker.getUnitsLoadedOnAlliedTransports
    ThisTurn`): si possono caricare unità proprie su un trasporto alleato, ma non caricarle e scaricarle
    nello stesso round, e solo il proprietario muove le sue unità ⇒ i tedeschi salgono sui trasporti
    italiani nel turno tedesco, l'Italia porta il trasporto in 96 nel suo turno, i tedeschi scendono in
    Libia/Tobruk nel turno tedesco successivo. Raccolta tedesca di D: Southern Italy + Northern Italy
    (tolta Greater Southern Germany, che è nel fronte Ovest e non è un porto).
  - B (sperimentale): "Leone marino" (Germans R1-3, porti Western Germany/112, Denmark/112,
    Germany/113, raccolta 112, bersagli United Kingdom, Scotland, critico).
- **Bersagli = obiettivi del piano** (`PianoAttivo`): per le nazioni di `nazioni` ogni bersaglio è un
  obiettivo con peso `peso × 0.8^posizione` (se non lo è già nella fase) ⇒ bonus di priorità, desiderata
  ≥ base (≥ 80 se `critico`), regola "obiettivo" dello step 2d. `ProPlusTuning.isLandingOnlyTarget`:
  bersaglio senza terre proprie/alleate confinanti (solo via mare) ⇒ **minima = desiderata** (sbarco solo
  alla win% desiderata, Equilibrato 80). Lo sbarco lo fa il combattimento di Hard (trasporti carichi o
  caricabili in raggio, scramble controllato come Hard Beta dallo step 3c-bis, battaglia navale
  preliminare già gestita da Hard).
- **Esecuzione** (`OperazioniAnfibie.esegui`, chiamata da `ProPlusAi.move` nel non-combattimento reale,
  prima di quello di Hard; mai nelle simulazioni): trasporti puri propri assegnati all'operazione con
  zone più vicine (≤ 6 zone); in ordine carichi, vuoti in porto, altri:
  - *carico*: truppe di terra con attacco > 0 (no antiaerei) al porto, le più grandi prima, finché c'è
    posto; da una capitale propria solo finché la win% nemica sulla capitale resta ≤ 25
    (`CAPITAL_GUARD_THRESHOLD`); in una zona di raccolta solo se la flotta è sicura; se nel porto
    aspettano truppe di un'altra nazione dell'operazione il trasporto resta vuoto per loro;
  - *trasferimento*: verso la zona di raccolta più vicina, fermandosi nella zona più lontana **sicura**:
    win% del massimo attacco nemico (stima di Hard con i nemici reali dello step 3c) ≤ 100 −
    desiderata del livello effettivo della zona (Equilibrato: 20%). Se non lo è, navi da guerra proprie
    entro 2 zone (non portaerei, non da zone con propri trasporti) si aggiungono come scorta, la più
    vicina/economica prima, max 6, finché lo diventa;
  - alla raccolta: bersagli in ordine, il primo amico confinante ⇒ sbarco subito (Libia, Marocco,
    Egitto); il primo nemico raggiungibile (2 zone) ⇒ attesa carichi per il combattimento del turno dopo;
    flotta già carica dall'inizio del turno senza sbarco ⇒ "bersaglio troppo forte": truppe a terra sul
    primo bersaglio amico o porto confinante (dal porto Hard le ricarica nel combattimento);
  - *spola*: trasporto vuoto verso il porto con più truppe in attesa (pari: più vicino; senza truppe: il
    porto con fabbrica), prova il porto successivo se la rotta non è sicura; in porto resta lì se sicuro;
  - *nazione con trasporti alleati* (Germania in D): scarica le sue truppe a bordo da un turno precedente
    sul primo bersaglio amico confinante; carica le truppe in porto sui trasporti alleati con posto se la
    zona è sicura;
  - unità mosse o tenute (trasporti, carico, scorta, navi da guerra della zona) ⇒ `ProTuning.heldUnits`
    ⇒ `ProNonCombatMoveAi` le mette tra le "non muovibili" (il carico solo fuori dalle mosse). Flotta in
    una zona non sicura ⇒ non tenuta: Hard la porta nella zona più sicura.
- **Soste sicure e scorta** (fix della partita di Matteo, build 315bcc2, Alleati Pro+ piano 1 contro Asse
  umano: R7-R9 trasporti USA carichi mandati da 101 a 108 Sea Zone senza scorta, "scorta 3" rimasta in 101, e
  affondati ogni turno; la logica è la stessa in 011a5ac). Cause nel codice: (a) zona senza attacco nemico
  stimato ⇒ "sicura" anche senza navi da guerra (uscita anticipata di `safety`); (b) i candidati di scorta
  escludevano le zone con trasporti propri, quindi le navi nella zona di partenza dei trasporti non li
  accompagnavano mai; (c) nessuna memoria delle perdite. Ora (`OperazioniAnfibie.safety`/`makeSafe`):
  ogni zona di fine movimento (non solo la raccolta) richiede **almeno 1 nave da guerra presente** se non è
  la zona di un porto dell'operazione (niente trasporti soli fuori dal porto, anche con stima nemica 0) e
  win% del miglior attacco nemico ≤ soglia del livello effettivo; le navi della zona di partenza dei
  trasporti possono fare da scorta e si muovono nella stessa zona d'arrivo; **memoria del pericolo**
  (`lossRound`, dai `BattleRecords` tramite gli helper pubblici): zona dove unità delle nazioni
  dell'operazione (truppe o vettori) hanno perso TUV difendendo negli ultimi `DANGER_ROUNDS` = 3 round ⇒
  soglia dimezzata (margine doppio). Nessuna sosta sicura ⇒ la flotta non parte, diario "nessuna sosta
  sicura verso X, la flotta resta in Y (soste: Z: win% nemica A% > soglia B% (scorta N)[, zona pericolosa:
  perdite al round R, soglia dimezzata][, trasporti senza scorta]; ...)". Rotta libera più lunga di 6 zone
  (deviazioni, es. nella mappa Global di test il giro del mondo via Panama) ⇒ "nessuna rotta diretta",
  la flotta aspetta. Vale per trasporti carichi, spola dei vuoti (fuori porto con scorta) e scorte della
  flotta combinata.
- **Acquisti** (`OperazioniAnfibie.acquisti`, calcolati in `ProPlusAi.purchase` sul tabellone reale prima
  della simulazione, `ProPlusTuning.prepareOperationPurchases`): obbligati aggiunti agli ordini del piano
  (al posto della regola "+1 trasporto per l'imbarco" dello step 3b-ter): trasporti (max 2 per turno, fino
  a `trasporti`) se le truppe in attesa ai porti superano il posto libero (2 unità per trasporto) o non ci
  sono trasporti; altrimenti fanteria (max 4) se il posto supera le truppe; 1 cacciatorpediniere se le
  navi da guerra ai porti e alla raccolta sono meno di `scorta_minima`. Etichetta degli ordini
  "+ operazione X: N categoria (motivo)".
- **Diario** (scritto all'inizio del movimento, dopo gli esiti delle battaglie): "Operazioni anfibie:" +
  per operazione "Operazione X: stato (preparazione / in rotta / sbarco / bloccata) - trasporti N, truppe
  a bordo N, scorta N[, sbarcate nel turno N unità su ...]; prossimo passo: ...; motivo: ..." + "mosse:"
  + "acquisti chiesti nel turno". Stato: sbarco = unità della nazione scaricate nel combattimento su un
  bersaglio; bloccata = un motivo (scorta insufficiente, zona non sicura, bersaglio troppo forte, nessuna
  rotta, porto esposto); in rotta = truppe a bordo; altrimenti preparazione. Il prossimo passo con flotta
  carica alla raccolta riporta la win% stimata dello sbarco sul primo bersaglio nemico (truppe a bordo +
  truppe nei porti vicini). JSON `operazione_anfibia`.
- **Riparazioni** (punto 3 dello step): i "PU non spesi" della Germania in D (40/53, 47/53, 49/56 in
  68f095c) sono **riparazioni delle fabbriche** bombardate da UK/USA (le differenze coincidono round per
  round con i bombardamenti su Western Germany del round prima; R3/R4: 6/7 PU). La cassa a fine turno
  non resta. Il diario ora scrive "(spesi X di Y PU, riparazioni fabbriche R PU, avanzati A PU)" e JSON
  `pu_riparazioni`, `pu_avanzati`; colonna "PU riparazioni" nel riepilogo.

## Coordinamento alleato (step OPERAZIONI ANFIBIE-BIS, solo Pro+)

`ai/proplus/TestaDiPonte` + agganci in `OperazioniAnfibie`, `ProPlusTuning`, `PianoAttivo`. Hard identica:
nuovo hook `ProTuning.keepsBridgehead` (default vuoto) chiamato in `ProCombatMoveAi` solo dopo che
`keepsAttackNotWorthIt` non ha tenuto uno sbarco che Hard scarta.
- **Coppia** (`TestaDiPonte.coppie`, `PianoAttivo.operazioniCombinate`): operazioni dello stesso piano, in
  vigore nel round, di nazioni diverse e alleate con una zona di raccolta in comune (piano 1: Overlord USA
  + Overlord UK, raccolta comune 110). Chi muove prima: ordine degli step della sequenza (Europe 1940:
  Germans, Russians, **Americans, British**, Italians, French; nessun turno dell'Asse tra USA e UK).
  Bersagli comuni nell'ordine dell'operazione di chi muove per primo.
- **Flotta combinata**: la sicurezza di una zona conta già le navi alleate presenti; per chi muove per
  primo si aggiungono le navi da guerra del partner che possono raggiungere la zona comune nel suo turno
  (entro 2 zone e il loro movimento, non portaerei, non da zone con trasporti del partner). Nel turno del
  partner (`joinCombinedFleet`) le sue navi entro 2 zone raggiungono la zona dove ci sono trasporti
  dell'altra nazione finché la flotta combinata è sicura (diario "scorta alla flotta combinata").
- **Soglia di sicurezza della flotta** (tutte le operazioni, anche D/B/2): nemico ≤ 100 − **minima** del
  livello effettivo della zona (Equilibrato 40%, Audace 48%), prima 100 − desiderata (20%). Piano 1: fasi
  R1-2 (Mari 0), R3 (Mari +1), R4+ (Mari +1).
- **Truppe a terra nel porto di raccolta** (scoperta dello step): il combattimento di Hard non sa usare
  trasporti caricati in un turno precedente (`ProTerritoryManager.findAmphibMoveOptions` toglie le
  opzioni senza territori da cui caricare: `transportMap.values().removeIf(Collection::isEmpty)`), per
  questo in 28681cd gli USA con 11 truppe a bordo in 110 e stima 100% non valutavano nemmeno Normandy
  ("bersaglio troppo forte" il turno dopo). Ora, se la zona di raccolta è anche zona di un porto amico
  dell'operazione con un bersaglio nemico in raggio (Overlord: 110/United Kingdom; Leone marino:
  112/Western Germany), un trasporto che vi arriva carico mette subito le truppe a terra nel porto e i
  trasporti vuoti aspettano lì (quanti ne servono: 2 truppe per trasporto; gli altri fanno la spola verso
  gli altri porti con truppe): il combattimento successivo di Hard carica e sbarca nello stesso turno.
  Nessun imbarco "in attesa" nella zona di raccolta-porto.
- **Testa di ponte a due tempi**: chi muove per primo sbarca su un bersaglio comune solo-via-mare con
  minima = **desiderata del livello effettivo** del bersaglio (Normandy con Ovest +1 = Audace 72; prima 80;
  la desiderata con cui Hard assegna le unità resta 80 per gli obiettivi). Se Hard scarta lo sbarco per
  valore (non tenibile) `ProPlusTuning.keepsBridgehead` lo tiene (`KEPT_BY_BRIDGEHEAD` = "bridgehead")
  quando win ≥ desiderata effettiva e il contrattacco nemico massimo (unità max nemiche di Hard) contro
  superstiti + **rinforzi del partner** ha win% ≤ 100 − minima del livello del bersaglio (Audace 48%).
  Rinforzi (`TestaDiPonte.rinforzi`, distanze solo marittime, flotte nemiche ignorate): truppe del partner
  a bordo di suoi trasporti in raggio di una zona adiacente al bersaglio + truppe nei porti della sua
  operazione caricabili da un suo trasporto vuoto (porto + zona adiacente entro il movimento), dalla
  capitale solo finché la win% nemica sulla capitale resta ≤ 25%. Anche il controllo "trasporti esposti"
  tiene lo sbarco (`keepsLandingWithExposedTransports`) se è un bersaglio comune di chi muove per primo con
  win ≥ desiderata effettiva (la tenuta si verifica dopo). Se Hard tiene già lo sbarco per valore non si
  scarta nulla. Il partner nel suo non combattimento (`reinforceBridgehead`): primo bersaglio comune del
  partner con sue truppe di terra ⇒ i suoi trasporti (carichi, o vuoti che caricano in un porto in raggio)
  scaricano lì tutte le truppe. Senza testa di ponte il partner segue la regola normale (80).
- **Stesso bersaglio e scarto degli sbarchi** (chiusura dello step, hook `ProTuning.dropsLanding`, default
  vuoto, chiamato in `ProCombatMoveAi` per ogni sbarco pianificato non di logoramento **prima** delle
  regole di Hard: può togliere sbarchi che Hard terrebbe; motivo nel diario e nel JSON):
  - chi muove per primo sbarca solo sul **bersaglio della coppia** = il primo bersaglio comune, in
    ordine Normandy Bordeaux > Holland Belgium > Norway, ancora pianificato dal combattimento (un
    bersaglio non raggiungibile o sotto la minima non è pianificato ⇒ si passa al successivo); gli
    sbarchi sugli altri bersagli comuni sono scartati (`bridgehead_other_target`); le unità tornano
    all'assegnazione di Hard;
  - sul bersaglio della coppia lo sbarco è scartato se il contrattacco stimato dopo i rinforzi del
    partner supera 100 − minima del livello effettivo (`bridgehead_not_held`), anche se Hard lo
    terrebbe; con contrattacco ≤ soglia decide Hard (o `keepsBridgehead` se Hard lo scarta);
  - chi muove per secondo non sbarca su altri bersagli comuni mentre il partner tiene una testa di
    ponte (`bridgehead_other_target`): rinforza quella nel non combattimento.
- **Bersagli per fase** (`bersagli_condizionati` dell'operazione, `Strategia.CondizioneBersaglio`,
  `strategia/CondizioniBersaglio`, applicati in `PianoAttivo` alle operazioni proprie e a quelle
  combinate; `PianoAttivo.bersagliCompleti` = tutti, anche non attivi): piano 1, Overlord USA e UK
  `["Normandy Bordeaux", "Holland Belgium", "Norway"]` con Holland Belgium attivo **dal R8**, oppure prima
  se la Germania ha perso la capitale (un territorio con `capital` = Germans non suo) **o** il suo TUV di
  terra (senza infrastrutture) sul fronte Ovest è < 50% del riferimento. Riferimento = lo stesso TUV la
  prima volta che la condizione viene letta nella partita, salvato nella proprietà `"Pro+ TUV iniziale:
  Germans Ovest"` (stringa); con gli Alleati Pro+ è il primo turno alleato del R1 (dopo quello tedesco).
  Quindi R1-R7: Normandy, poi Norway. Holland tolto dagli obiettivi di fase R4+ (è obiettivo tramite
  l'operazione quando è attivo). Overlord USA: `trasporti` 4 → 8.
- **Bersaglio della coppia per chi muove per primo** (`TestaDiPonte.bersaglioScelto`): il primo bersaglio
  comune attivo non ancora alleato, senza ripiego: gli USA non sbarcano su nessun altro bersaglio
  dell'operazione (anche non attivo) finché Normandy è nemica (accumulo); presa Normandy, Norway.
- **Accumulo** (`OperazioniAnfibie.Accumulo`, nel non combattimento degli USA, chi muove per primo):
  truppe USA nel porto di raccolta (United Kingdom) + a bordo dei trasporti USA nelle zone di raccolta
  comuni, imbarcabili sui trasporti USA entro 2 zone (dalla più grande); win% contro i difensori attuali
  del bersaglio (senza aerei né bombardamento) vs desiderata del livello effettivo (Normandy, Ovest +1:
  72). Pronto = win% ≥ soglia o sbarco su un bersaglio comune nel turno. Lo sbarco vero resta del
  combattimento di Hard (minima = desiderata effettiva) con la regola di tenuta. Nel frattempo i
  trasporti portano le truppe in United Kingdom e gli acquisti dell'operazione per il posto libero sono
  divisi fanteria/artiglieria/carri_mech in proporzione al mix del piano (`OperazioniAnfibie.landShares`,
  resti maggiori; prima solo fanteria).
- **Stallo** (`strategia/StalloOperazioni`, proprietà `"Pro+ operazione: <nome>"` = JSON {ultimo_pronto,
  round_senza, stallo}): dal R5 (o dal round dopo l'ultimo "pronto") 3 round senza raggiungere la soglia
  ⇒ "in stallo" finché non torna pronta. `Valutazione`: un'operazione del piano in stallo peggiora lo
  stato di un livello (IN LINEA → IN RITARDO → IN CRISI), JSON `operazioni_in_stallo`, testo
  "operazioni in stallo: ...". Nessun cambio di piano (step 3d).
- Diario a ogni turno USA: "Overlord USA: accumulo (Americans X unita' in United Kingdom, N imbarcabili su
  T trasporti, win% Normandy Bordeaux Y% / soglia Z%)" (o "pronto"), con " - Overlord USA IN STALLO: N
  round dal R5 senza raggiungere la soglia"; JSON `accumulo` {bersaglio, porto, unita_porto, imbarcabili,
  trasporti, win, soglia, pronto, round_senza, stallo}. Autoplay: colonna "Operazione in stallo" per
  partita, "Sbarco USA entro R9" e "In stallo" per configurazione.
- **Diario**: righe "flotta combinata: 110 Sea Zone: navi Americans N, British M (+K in arrivo nel turno di
  British)" e testa di ponte ("testa di ponte di Americans su X, rinforzo di British nel suo turno: win%
  sbarco W% (desiderata D%), tenuta stimata dopo il rinforzo di British (N unita'): contrattacco nemico
  C% (senza rinforzo C0%) <= soglia S%"; per il partner "testa di ponte di Americans su X, rinforzo di
  British: N unita'"; teste di ponte valutate nel combattimento e scartate). La tenuta del primo è
  ricalcolata nel suo non combattimento con i superstiti reali; win% sbarco dalla valutazione del
  combattimento o dal record dell'attacco. JSON `operazione_anfibia`: `flotta_combinata`,
  `testa_di_ponte`, `valutazione_testa_di_ponte` {territorio, testa_di_ponte, rinforzo, win_sbarco,
  desiderata, contrattacco_senza_rinforzo, contrattacco_dopo_rinforzo, soglia, rinforzi, tenuta}.
  Riga dell'attacco tenuto: "tenuto da Pro+ ... - testa di ponte: ...".
- **Autoplay**: `Monitor.WEST_EUROPE` (Normandy Bordeaux, France, Southern France, Holland Belgium,
  Norway, Denmark, Western Germany, Germany, Greater Southern Germany), `ovest_alleato` per round
  (territori di WEST_EUROPE degli Alleati a fine round); riepilogo `usa_sbarcate_ovest` (unità americane
  di sbarchi veri in WEST_EUROPE per round) e `prima_testa_di_ponte` (primo sbarco vero britannico/
  americano in WEST_EUROPE il cui territorio è alleato a fine del suo round e del successivo);
  `riepilogo-generale.md` sezione "Coordinamento alleato: sbarchi USA e teste di ponte" (per partita e
  per configurazione: sbarco USA entro R7, teste di ponte ≥ 2 round, round medio, unità USA per round).

## Postura, cambio piano, contromosse (step 3d-1, solo Pro+)

`strategia/Contromosse`, chiamata da `Valutazione.inizioRound` (primo turno Pro+ dell'alleanza nel round,
dati reali) dopo avanzamento e lettura. Hard identica (nessuna AI Hard arriva qui), piano N senza effetti
(`contromosse: false` ⇒ postura `NESSUNA`, mai cambio, niente rientro). Decisioni indipendenti dal diario.
- **Numeri** (`stato_maggiore` nel file, `Strategia.Parametri`; scelti, non tarati): `round_crisi` 2,
  `inerzia_round` 3, `max_cambi` 2, `margine_cambio` 0.1, `soglia_lettura` 0.5, `bonus_contrasto` 0.25,
  `proroga_tappe` 2, `peso_rallentamento` 8, `peso_contrasto` 20, `round_contrasto` 2, `corsa_pari` 2,
  `distanza_forze` 2, `distanza_attaccabile` 2, `soglia_contrasto` 0.35, `vittoria` {Axis: {vc: 8},
  Allies: {territori: [Germany, Southern Italy], richiesti: 2}} (come le condizioni di vittoria dell'XML:
  gli Alleati partono con 8 VC su 11, contarle darebbe "vittoria in 0 round" dal R1).
- **Cambio piano** (`Contromosse.cambio`): condizione = piano in vigore in crisi (stato IN CRISI **o** una
  sua operazione in stallo) in `round_crisi` round di fila con quel piano, meno di `max_cambi` cambi,
  almeno `inerzia_round` round dall'ultimo cambio. Alternative = `subentri` (A→D, D→A, C→A, B→A, 1→2,
  2→1, 3→1/2). Punteggio = (tappe + forze + stato)/3 + contrasto: tappe = quota delle tappe del piano
  tenute o con unità di terra dell'alleanza entro `distanza_forze`; forze = TUV terra+aerei nostro /
  (nostro + nemico) entro `distanza_forze` dai bersagli non tenuti (tappe, obiettivi della fase del round,
  bersagli delle operazioni); stato = 0 per il piano in vigore (è in crisi), 0.5 per le alternative;
  contrasto = `bonus_contrasto` se il piano `contrasta` il piano nemico più probabile letto oltre
  `soglia_lettura` ("chi mette in crisi chi": 1 contrasta A, B, C; 2 contrasta D; A contrasta 2, 3; D
  contrasta 1). Cambio se la migliore alternativa supera il piano in vigore di `margine_cambio`.
  **Formula (dallo step 3d-1-bis)**: punteggio(P) = (tappe + forze + stato)/3 + contrasto, con
  contrasto = `bonus_contrasto` (0.25) **solo se P è un'alternativa** (un subentro) e `contrasta` il piano
  nemico più probabile letto oltre `soglia_lettura`; per il piano in vigore contrasto = 0, perché qui è
  sempre in crisi (IN CRISI o operazione in stallo: solo allora si valuta), JSON `contrasto_escluso` =
  "piano in vigore in crisi" quando il bonus gli spetterebbe. Prima (3d-1) il bonus andava anche al piano
  in vigore e lo teneva sopra il 2 in 6 partite su 8. Senza cambio il motivo è "nessuna alternativa
  migliore di <margine> (1 0.33 = (tappe a + forze b + stato 0.00)/3 + contrasto 0.00; 2 ... )". Al cambio:
  `StatoMaggiore.cambia`, stallo delle operazioni del nuovo piano ripartito (`StalloOperazioni.riparti`),
  avanzamento ricalcolato col nuovo piano; le sue tappe non sono in ritardo prima di round del cambio +
  `proroga_tappe` (`entro_round_effettivo` nel JSON). La fase è quella del round corrente; acquisti,
  raccolta e operazioni seguono il nuovo piano dallo stesso round (`PianoAttivo` legge lo stato).
- **Corsa** (`Contromosse.Corsa`): per alleanza misura = VC tenute (o territori di `vittoria` tenuti),
  tendenza = (misura ora − misura dell'ingresso dello storico di 3 round fa, o il più vecchio) / round,
  round alla vittoria = (obiettivo − misura) / tendenza (`mai` = 99 se tendenza ≤ 0; 0 se raggiunto). Pari
  se entrambe `mai` o differenza ≤ `corsa_pari`.
- **Postura**, in quest'ordine: `DIFENSIVA` (piano IN CRISI e nemico più veloce ⇒ rischio −1 su tutti i
  fronti dopo il modificatore della fase, `PianoAttivo.livelloFronte`; quota del piano 0 negli acquisti ⇒
  la difesa della minaccia reale viene prima del mix senza tetto, etichetta "[postura DIFENSIVA ...]");
  `CONTRASTO` (nemico più veloce, piano nemico più probabile letto ≥ `soglia_contrasto`, almeno un suo punto
  critico attaccabile = unità nostre con attacco > 0 nel bersaglio o entro `distanza_attaccabile`, meno di
  `round_contrasto` round di contrasto di fila ⇒ i punti attaccabili sono obiettivi di tutte le nazioni
  dell'alleanza con peso `peso_contrasto`); `RALLENTAMENTO` (corsa pari e piano nemico letto oltre
  `soglia_lettura` ⇒ tutti i suoi punti critici presenti obiettivi con `peso_rallentamento`);
  `OFFENSIVA` altrimenti (piano IN LINEA e in vantaggio, **ma anche ogni caso non coperto**: nessun
  effetto; il motivo dice quale). Contro-obiettivi = obiettivi normali del piano (bonus di priorità,
  desiderata ≥ livello base, regola "obiettivo" dello step 2d; mai neutrali).
- **Punti critici** (`Contromosse.places`, bersagli per l'alleanza che contrasta): `territorio` = i
  territori se sono dell'alleanza del piano (Egypt conta solo se l'Asse l'ha preso); `unita` = luoghi di
  `territori`/`zone` o del `fronte` con unità `unita`/`classi` di `nazione` (terra: solo se del nemico);
  `flotta` = zone con navi di `nazione` (assente = qualunque nazione del piano); `stack_avanzato` = territorio
  dell'alleanza del piano con unità di terra di `nazione` confinante con terra nostra, il più lontano dalla
  capitale (distanza via terra), a parità il meno sostenuto (meno territori confinanti del piano), poi più
  unità. Dati: A stack tedesco, Romania, Egypt; B trasporti tedeschi in 112-115, aerei tedeschi sul fronte
  Ovest; C come B fino al R3; D trasporti e flotta italiani in 92-99, Egypt, Gibraltar; 1 flotta (qualunque
  nazione alleata) in 104/109/110; 2 flotta USA in 91/92, Egypt, Malta; 3 e N nessuno.
- **Rientro** (`OperazioniAnfibie.rientro`, in `ProPlusAi.move` nel non combattimento reale prima delle
  operazioni, per ogni piano con contromosse anche senza operazioni): proprietà `"Pro+ a bordo: <nazione>"`
  = {id trasporto: {zona, dal_round, carico, rientro}} aggiornata a ogni non combattimento. Trasporto puro
  con mie truppe a bordo nella **stessa zona con lo stesso carico** da un round precedente (o già in
  rientro), fermo, non in una zona di raccolta delle operazioni del piano (lì scarica già la regola
  "bersaglio troppo forte") ⇒ costa amica (terra propria o alleata) più vicina via mare (entro 6 zone), a
  parità un porto delle operazioni del piano, poi terra propria; zona d'arrivo sicura (win% nemica ≤ 100 −
  minima del livello della zona; trasporto senza navi da guerra = 100%; **memoria del pericolo dallo step
  3d-1-bis**: zona dove unità della nazione hanno perso TUV difendendo negli ultimi 3 round ⇒ soglia
  dimezzata, testo "zona pericolosa: perdite al round R, soglia dimezzata"); fuori portata ⇒ verso di lei
  fino alla zona sicura più lontana (stessa soglia; resta "in rientro"). Truppe a terra, trasporto e truppe tenuti
  (`heldUnits`). Diario: rapporto "Rientro truppe a bordo" tra le operazioni anfibie.
- **Stato strategico** (JSON `stato_strategico` nell'ingresso dello storico, quindi nel diario e in
  `decisioni.jsonl` con l'evento `stato_maggiore_round`): {alleanza, round, piano, nome_piano, fase, stato,
  lettura {piu_probabile, probabilita, probabilita_piani}, corsa {vc, obiettivo_vc, tendenza,
  round_alla_vittoria, esito}, postura, motivo, contro_obiettivi [{territorio, punto_critico, attaccabile,
  peso, ruolo}], punti_critici_nemici, cambio_piano {round_in_crisi, cambi_fatti, valutazioni [{piano,
  tappe_raggiungibili, forze_vicine, tuv_nostro, tuv_nemico, stato, contrasto, punteggio}], scelto,
  motivo} (solo se valutato; altrimenti `cambio_piano_motivo`), cambi_piano}. L'ingresso ha anche `piano`.
  `PianoAttivo` usa solo l'ingresso del round corrente con lo stesso piano.
- **Diario**: nel blocco dello stato maggiore "Stato maggiore: postura X perche' ...; piano Y (cambiato da
  Z perche' ...)" (o "(in vigore dal round N)"), "Contro-obiettivi principali/secondari: ...",
  "Valutazione dei piani: ..." quando valutati; nell'intestazione del turno "(subentrato al round N)" e
  ", postura X".
- **Autoplay**: `Monitor` per round e alleanza `piano` (dell'ingresso), `postura`, `motivo_postura`,
  `contro_obiettivi`, `cambio`; `riepilogo.md` colonna "Postura" e sezione "Piani e posture";
  `riepilogo-generale.md` sezione "Piani e posture dello stato maggiore" (per partita: piani con round e
  motivo dei cambi, posture per tratti di round; per configurazione: cambi totali, partite con cambi,
  piano finale).

## Trasporti negli sbarchi del combattimento (step 3d-1-bis, solo Pro+)

`ai/proplus/TrasportiSbarco`, chiamata da `ProPlusTuning.checksLandingTransports`. Hard identica: hook nuovi
`ProTuning.checksLandingTransports` (default vuoto ⇒ regola "transports exposed" di Hard) e
`ProTuning.unloadZone` (default vuoto ⇒ rotta di Hard), chiamati in `ProCombatMoveAi.
removeTerritoriesWhereTransportsAreExposed` (dopo `calculateAmphibRoutes`, zone di scarico note) e in
`ProMoveUtils.calculateAmphibRoutes` (solo combattimento). Per Pro+ sostituisce la regola di Hard e le sue
eccezioni Pro+ (`keepsLandingWithExposedTransports`: regola obiettivo e testa di ponte, non più usate).
- Per ogni zona dove finiscono trasporti e navi da bombardamento dello sbarco: difensori = navi alleate già
  lì e non usate nel combattimento + quelle in arrivo + navi da guerra del partner che raggiungono la zona
  di raccolta comune nel suo turno (come le soste sicure); win% nemica = miglior attacco della stima di Hard
  con i nemici reali (step 3c, la stessa delle soste), 100% senza navi da guerra; **perdita attesa = win% ×
  TUV delle mie unità navali nella zona** (trasporti + scorta propria; il carico è già a terra).
- Guadagno = (valore della conquista + **valore strategico**) × win% + TUV atteso della battaglia (valore
  della conquista = quello di Hard in quel controllo: produzione + obiettivi nazionali, ×4 se capitale).
  **Valore strategico (chiusura dello step)** = `TrasportiSbarco.TUV_PER_WEIGHT` (**1.0**: 1 punto di peso
  = 1 TUV; scelto, non tarato: i pesi del file, 10-20, valgono 1-3 trasporti) × (peso del bersaglio come
  obiettivo della fase della nazione nel file dati, `PianoAttivo.pesoObiettivoFase` + peso come bersaglio
  attivo delle sue operazioni anfibie, `peso × 0.8^posizione`, `PianoAttivo.pesoBersaglioOperazione`; contro-
  obiettivi della postura esclusi). Es. Normandy per gli USA nel piano 1 dal R3: 0 + 15; United Kingdom per la
  Germania in B R2-3: 20 + 20. L'eccezione "critico" resta invariata. Diario: "... + valore strategico V x win
  W% (obiettivo P + operazione Q)".
- Tenuto se guadagno > perdita attesa, oppure se il bersaglio è obiettivo **critico** della fase
  (`PianoAttivo.isCritico`) e win% > desiderata (`ProPlusTuning.desiredWinPercentage`). Altrimenti, per
  ogni zona con perdita: le altre zone di mare confinanti col bersaglio, senza unità nemiche, raggiungibili
  in questo turno da tutti i trasporti della zona (carico a bordo o confinante con la zona di partenza),
  senza scramble nemico che li batte; scelta quella che riduce di più la perdita totale (perdita che resta
  nella zona lasciata, dove restano le navi da bombardamento, + quanto i trasporti aggiungono nella nuova).
  Se così il guadagno supera la perdita lo sbarco si fa da lì (`ProLandingTransports.unloadZones` ⇒
  `transportTerritoryMap` + `unloadZone` ⇒ la rotta del combattimento porta il trasporto carico in quella
  zona e scarica da lì; solo per lo sbarco su quel bersaglio), altrimenti è scartato.
- Diario: scartato "<territorio>: ... - trasporti esposti dopo lo sbarco: perdita attesa X TUV > guadagno Y
  (<zona>: win% nemica W% x T TUV (trasporti N, scorta M) = P; guadagno Y = conquista C x win W% + TUV
  battaglia S)[; scarico spostato: A -> B (n)][; zone alternative: B perdita P, ...]"; tenuto con perdita > 0
  "; trasporti dopo lo sbarco: perdita attesa X TUV <= guadagno Y (...)" o "; tenuto: obiettivo critico del
  piano, win W% > desiderata D%". Codici `transports_after_landing` / `kept_transports_after_landing`; JSON
  dell'attacco `trasporti_dopo_sbarco` (testo), `tuv_nemico_trasporti` = perdita, `valore_sbarco` = guadagno.
- Autoplay (`Monitor`, per nazione e round): `trasporti_persi` (trasporti sulla mappa dopo un passo e
  spariti dopo il successivo, qualunque causa), `tuv_trasporti_persi`, `tuv_sbarchi` (TUV perso dal
  difensore − attaccante nelle battaglie dove la nazione ha sbarcato truppe vere nel combattimento);
  `riepilogo-generale.md` sezione "Trasporti persi e sbarchi (step 3d-1-bis)": per configurazione e nazione
  trasporti persi per round (somma dei semi), totale, TUV trasporti persi, TUV sbarchi.

## Strumenti di ritardo (step 3d-2, solo Pro+)

**Dallo step CONTRATTO STRATEGICO il decisore a regole li tiene tutti spenti**: si accendono solo con le direttive
(`tattiche`), vedi "Contratto strategico". Il "Decisore a regole" descritto sotto e' ora `Tattiche.perRuoloEPostura`
(solo test).

Decisione di Matteo (8 nov): la parte deterministica fa il "COME" ed e' congelata; il "COSA e PERCHE'" passera' a un
decisore (regole oggi, LLM domani) tramite un contratto JSON (step successivo). Questo step aggiunge solo
**strumenti eseguibili accesi/spenti da interruttori**; nessuna formula di convenienza, solo paletti fissi nel file dati.
Hard identica (hook nuovo `ProTuning.dropsLandAttack`, default vuoto), piano N senza effetti (`contromosse: false` ⇒
nessuno strumento).
- **Interruttori** (`strategia/Tattiche`): struttura `tattiche_attive` nell'ingresso del round dello storico dello stato
  maggiore (`stato_strategico.tattiche_attive`, quindi salvata nella partita):
  `{"<strumento>": {"<nazione>": {"fronti": [], "perche": "..."}}}`; nazione assente = spento, `fronti` vuoto = tutti.
  Strumenti: `blocco_terrestre`, `ritirata_combattuta`, `blocco_navale`, `caccia_trasporti`. Un decisore futuro deve solo
  scrivere questa struttura. **Decisore a regole** (`Tattiche.decidi`, chiamato in `Contromosse.statoStrategico`): nazioni
  del campo `ritarda` del piano (Europe 1940: Russians nei piani alleati 1, 2, 3) con "ruolo ritarda nel piano X" + tutte
  le nazioni dell'alleanza in postura RALLENTAMENTO o DIFENSIVA ("postura X"). Letti da `PianoAttivo.tattica(strumento,
  fronte)`. Diario: riga "Tattiche attive: ..." nel blocco dello stato maggiore (solo se qualcuno e' attivo).
- **Dati**: per piano `ritarda` [nazioni] e `zone_di_passaggio` [zone di mare verso le zone di raccolta del piano, dove il
  NEMICO che lo legge mette i blocchi navali; B 111/110, C 111, D 96/98, 1 104/108/103, 2 102/103, A/N/3 nessuna,
  verificate sull'XML]; `stato_maggiore.ritardo` = `max_blocchi` 3, `distanza_percorso` 4, `max_navi_blocco` 2,
  `soglia_lettura_blocco` 0.5, `peso_caccia_trasporti` 15, `distanza_caccia` 2 (`Strategia.Ritardo`, scelti, non tarati).
- **Esecuzione** (`proplus/StrumentiRitardo`, in `ProPlusAi` nel non combattimento reale dopo rientro e operazioni
  anfibie, prima del non combattimento di Hard; unita' tenute con `heldUnits`):
  1. *Blocco terrestre*: territori propri confinanti con unita' mobili nemiche (terra, movimento >= 2: carri/mech; nemici
     reali dello step 3c) e un passo piu' vicini a un territorio chiave proprio (capitale, fabbrica, VC) entro
     `distanza_percorso` (via terra, territori non neutrali) ⇒ 1 fanteria ("lasciata" se c'e' gia' una fanteria propria,
     "portata" da un territorio vicino se il territorio e' vuoto). Prima i vuoti, poi distanza, capitale. Max 3 per turno.
     Fonte: un territorio senza minaccia reale, oppure dove il miglior attacco nemico **senza quella fanteria** vince
     comunque <= 100 − minima del livello effettivo (interpretazione di "mai togliendo difese a territori con minaccia
     reale": la lettura letterale vietava ogni fanteria vicino al fronte russo, minacciato ovunque dai carri).
  2. *Ritirata combattuta*: per ogni fronte attivo lo stack proprio con piu' TUV di terra; se il miglior attacco nemico
     vince > 100 − minima del livello effettivo, le unita' (non i blocchi) arretrano verso il territorio chiave proprio piu'
     vicino (altro dal suo; mai dalla propria capitale), fin dove arrivano. Combattimento (`ProPlusTuning.dropsLandAttack`,
     codice `delay_not_isolated`): attacchi di terra (non sbarchi, non logoramenti) tenuti solo se win% >= desiderata del
     bersaglio e contrattacco nemico <= 100 − minima (nessun contrattacco = isolato).
  3. *Blocco navale*: piano nemico piu' probabile letto > `soglia_lettura_blocco` ⇒ nelle sue `zone_di_passaggio`, in
     ordine, al massimo 2 sottomarini/cacciatorpediniere propri ("lasciata" se gia' li', altrimenti la nave raggiungibile
     piu' vicina; mai la scorta di trasporti propri; zona occupata dal nemico saltata).
  4. *Caccia ai trasporti* (`PianoAttivo.getCaccia`, calcolata a ogni `PianoAttivo`): zone con trasporti di nazioni in
     guerra con me, carichi o nelle zone di raccolta delle operazioni del piano nemico letto, con navi da guerra proprie
     (via mare) o aerei propri entro `distanza_caccia` ⇒ contro-obiettivi con peso `peso_caccia_trasporti` (bonus di
     priorita', desiderata >= livello base come gli altri contro-obiettivi).
- **Registro** `"Pro+ ritardo: <nazione>"` (proprieta' JSON, scritta nel non combattimento): {round, blocchi, navi,
  ritirata (id unita'), caccia [{zona, trasporti (id, visti a inizio turno)}]}; al turno dopo le unita' sparite = perse.
- **Diario**: tra le operazioni anfibie "Ritardo: <strumento> in X - <modo> <unita'>; <dettaglio> (perche' attivo:
  ...)", "Ritardo: caccia_trasporti in Z - N trasporti nemici carichi/in zona di raccolta (...)", "trasporti nemici
  affondati con la caccia: N", note (perche' niente), "Ritardo, totale del turno: ... perse negli strumenti dal turno
  prima: N (blocchi, navi, ritirata)". JSON evento `ritardo` {azioni, caccia, affondati_caccia, persi_dal_turno_prima,
  note}. Log AI "[Pro+] Ritardo: ...".
- **Autoplay** (`Monitor`): `territori_chiave` = cadute/riprese di Novgorod, Russia, Volgograd (proprietario non alleato
  del proprietario originale); per nazione e round `ritardo` {blocchi_messi/persi, navi_messi/persi, ritirata_messi,
  zone_caccia, affondati_caccia} letto dal registro (persi = id scomparsi dalla mappa dopo un passo; affondati = trasporti
  cacciati gia' spariti quando il registro e' scritto, cioe' dopo le battaglie del cacciatore). `riepilogo-generale.md`
  sezione "Strumenti di ritardo e fronte russo (step 3d-2)": per partita round di caduta, capitali cadute,
  messi/persi, ritirata, caccia; per configurazione partite con caduta e round medio; reddito russo per round.

## Contratto strategico (step CONTRATTO STRATEGICO, solo Pro+)

Decisione di Matteo: la parte deterministica fa il COME (congelata), un DECISORE fa il COSA/PERCHE'. Oggi il decisore
sono le regole (stato maggiore 3a-3d), domani un LLM (Claude Haiku 5.5; secret GitHub `ANTHROPIC_API_KEY` gia'
creato, **non usato** in questo step). Schema completo, esempi reali e regole di validazione:
**`proplus/strategia/contratto-v1.md`** (+ `proplus/strategia/esempi/`).
- **Flusso** (`Valutazione.inizioRound`, primo turno Pro+ dell'alleanza nel round, dati reali): avanzamento e lettura
  (`valuta`) → controllo di cambio delle regole (`Contromosse.cambio`, senza effetti) → `Decisore.Contesto` →
  `DecisoreRegole.esito` (sempre: e' anche il ripiego; simula il cambio senza scriverlo e calcola postura/contro-obiettivi
  con il piano scelto, identico a prima) → `Ingresso.of` (stato strategico) → decisore dell'alleanza (`Decisori.per`) →
  `Direttive.valida` (solo se non sono le regole) → applicazione: cambio piano (`StatoMaggiore.cambia`, stallo
  ripartito, `valuta` col nuovo piano), `stato_strategico` (delle regole; per un altro decisore ricalcolato col piano
  scelto e con postura/motivo/contro-obiettivi/tattiche presi dalle direttive), voce dello storico con `direttive`,
  `decisore` {nome, ripiego, avvisi}, `guerre`.
- **Lettori**: `PianoAttivo` legge SOLO le direttive del round (stesso piano), altrimenti `DecisoreRegole.base` (ordini
  base del file: stesso comportamento di prima della prima decisione): postura, `modificatore(fronte)` = rischio
  delle direttive (+ −1 in DIFENSIVA come prima), obiettivi = `bersagli` non "contromossa" (filtrati per nazione) +
  bersagli delle operazioni lanciate + contro-obiettivi (`origine: contromossa`) + caccia; operazioni senza quelle
  "annulla", `isInAttesa`/`isBersaglioInAttesa`/`perditaAccettata` (attendi e tetto delle perdite), lettura del nemico,
  tattiche (struttura di `Tattiche`, convertita dalla lista delle direttive). `pesoObiettivoFase` = bersagli non
  contromossa. `TrasportiSbarco`: bersaglio solo di operazioni in attesa ⇒ sbarco scartato ("operazione in attesa per
  direttiva"); perdita attesa <= perdita accettata (>0) ⇒ tenuto ("perdita entro il tetto della direttiva").
- **Strumenti di ritardo** (decisione di Matteo sul 3d-2): restano nel codice ma `DecisoreRegole` li tiene tutti spenti
  (`Tattiche.spente()`); la regola del 3d-2 (ruolo "ritarda" + postura) e' `Tattiche.perRuoloEPostura`, usata solo dai
  test. Si accendono solo con le direttive. Paletto del 3d-2 sul prelievo di fanteria invariato. Registro dei blocchi:
  `blocchi` = solo fanterie "portate", `blocchi_lasciati` a parte (le fanterie gia' nel territorio non contano come
  blocchi, ne' come perse); il diario scrive "N blocchi terrestri (piu' M fanterie lasciate dov'erano)".
- **Paletti** (qualunque decisore): guarnigione capitale (codice tattico), soglia minima assoluta 30%
  (`Direttive.SOGLIA_MINIMA_ASSOLUTA`, in `ProPlusTuning.attackMinWinPercentage`/`targetAttackMinWinPercentage`; i
  livelli hanno minime 45-65% quindi oggi non cambia nulla), perdita di trasporti accettata <= 30 TUV per alleanza per
  turno (somma ridotta in proporzione), max 2 cambi per partita e >= 3 round tra cambi (`Direttive.cambioNonAmmesso`,
  il piu' severo tra paletto e file dati).
- **Ingresso**: stime rapide senza dadi (`ProBattleUtils.estimateStrengthDifference`), battaglie da `BattleRecordsList`
  per riflessione (come il `Monitor`), ultimo rapporto delle operazioni nella proprieta' `Pro+ rapporti: <alleanza>`
  (scritta da `ProPlusAi` dopo le operazioni anfibie). Misurato in CI (288 ingressi, R1-R12): media 6.969 caratteri
  (~1.742 token a 4 caratteri/token), max 8.900; budget ~5.000 token.
- **File**: `stato-R<N>-<alleanza>.json` e `direttive-R<N>-<alleanza>.json` nella cartella della partita del diario
  (`DiaryRecorder.contractFiles`, solo con diario attivo; l'autoplay lo ha sempre). `DecisoreFile` legge gli stessi nomi.
- **Scelta**: pannello "Impostazioni Pro+" (riga "Decisore" per alleanza: regole/file + percorso + "Sfoglia..."),
  autoplay `--decisore`; proprieta' `Pro+ decisore: <alleanza>` / `Pro+ decisore file: <alleanza>`.
- **Golden Pro+** (`ai/pro/ProPlusGoldenTest`, `proplus/proplus-golden-global1940-europe.txt`, registrato su f4446c8+
  punto a, prima del refactoring): Global 1940 rinominata Europe 1940, Asse A / Alleati 1; stato maggiore R1-R10 su una
  mappa cambiata da un copione (cadute sovietiche, Francia, Egitto, Romania: IN CRISI, DIFENSIVA e cambio 1 → 2 al R10)
  con quello che la tattica legge per ogni nazione; per Germans/Russians/British R1 attacchi vincibili con soglie e
  bonus del piano, valori d'attacco, ordini di acquisto e ammassamento. **Non** registra la mossa completa ne' gli
  acquisti finali: l'ordine delle mosse dipende da HashSet di unita' (UUID diversi a ogni caricamento della mappa, anche
  in Hard) e gli acquisti usano `Math.random`. Test facoltativo `realEurope1940RoundOneReport` con
  `PROPLUS_GOLDEN_EUROPE_XML` (mappa reale, R1): report in `build/proplus/` da confrontare a mano.

## Stratega LLM (step INTEGRAZIONE LLM, solo Pro+)

Decisione di Matteo: lo stratega LLM decide il COSA/PERCHE' (direttive del contratto v1), la parte deterministica
esegue. Provider scelto: Claude Haiku 5.5. Hard identica, golden Hard e golden Pro+ (`DecisoreRegole`) identici:
con la modalita' "regole" (default di ogni partita finche' l'utente non sceglie altro nel pannello) nessun codice
nuovo cambia una decisione.
- **Modalita'** per alleanza (`Modalita`, proprieta' `Pro+ decisore: <alleanza>` = `auto` | `claude` | `chiave` |
  `file` | `regole`): Automatico = Claude Code se installato e collegato, poi la chiave API, poi le regole; Claude
  installato; Chiave API; File (`DecisoreFile`); Solo regole. Partita senza proprieta' = modalita' preferita del
  profilo utente (`regole` finche' non se ne sceglie una LLM nel pannello). `Decisori.fabbricaLlm` = punto di
  iniezione dei test (trasporti finti).
- **Trasporti** (`DecisoreLlm.Trasporto`, provati in ordine; ognuno puo' dire "non disponibile" senza chiamare):
  1. `ClaudeCode`: comando `claude` cercato nel PATH (come `where`) e in `%USERPROFILE%\.local\bin\claude.exe`
     (installer nativo), `%APPDATA%\npm\claude.cmd` (npm, cartella di default di npm: non scritta nei documenti di
     Claude Code), `~/.local/bin`, `/usr/local/bin`, `/opt/homebrew/bin`; verificato UNA volta per avvio del gioco con
     una chiamata breve (timeout 60 s). Chiamata: `claude -p --output-format json --model haiku --tools ""
     --strict-mcp-config --no-session-persistence --max-turns 2 --system-prompt-file <parte fissa>`, stato del round
     su stdin, cartella temporanea, timeout 120 s; risultato in `result`, token in `usage`, `total_cost_usd` = stima
     del client (compresa nell'abbonamento). Flag verificati sui documenti ufficiali (code.claude.com, 8 nov):
     `--json-schema` esiste ma non e' usato (lo schema passato come argomento su Windows/`.cmd` rischia problemi di
     virgolette: lo schema e' nella parte fissa del prompt). Claude gratuito non include Claude Code ⇒ la verifica
     fallisce ("non collegato"/"non include Claude Code") e si passa alla chiave.
  2. `ClientApi` con la chiave del fornitore scelto (`Fornitore`): **Anthropic** `claude-haiku-5-5` (ID e prezzi dalla
     documentazione ufficiale Anthropic: $0,10/$0,50 per MTok fino a 100K token di prompt; cache letta 0,1x,
     scrittura 1h 2x), Messages API `anthropic-version: 2026-10-21`, parte fissa in `system` con `cache_control`
     ephemeral **ttl 1h** (round di una partita umana anche a minuti di distanza), output strutturato
     `output_config.format` json_schema (`PromptStratega.schema()`, strict: oggetti chiusi, tutti i campi
     obbligatori), `effort: low`, **niente temperature** (Haiku 5.5 rifiuta i parametri di campionamento ⇒ la
     Fantasia per Haiku e' solo nel prompt); **DeepSeek** `deepseek-v4-flash` e **Groq** `openai/gpt-oss-120b` via chat
     completions compatibili OpenAI (`response_format` json_object, `temperature` = 0,2 × Fantasia). DeepSeek/Groq
     **non verificati sui siti ufficiali** (bloccati dal proxy della sandbox): `deepseek-chat` ritirato il 24/7/2026
     (nota ufficiale vista nei risultati di ricerca), prezzi da fonti terze, marcati nel file dei prezzi. Timeout 45 s,
     1 nuovo tentativo su errore di rete, timeout, 429, 5xx. Errori in italiano chiaro (401 chiave rifiutata, 402/400
     credito esaurito, 429 quota, 404 modello); la chiave e' mascherata in ogni testo d'errore.
  3. Nessun trasporto riuscito ⇒ `Decisore.NonDisponibile` ⇒ `Valutazione` usa le regole per quel round con
     l'avviso "stratega non disponibile (<motivi>): decidono le regole". Risposta non JSON ⇒ stesso ripiego
     (`json_non_validi`). Direttive non valide (piano non ammesso, postura sconosciuta) ⇒ ripiego di `Direttive.valida`.
     La partita non si blocca mai: il turno AI aspetta al massimo 120 s (Claude Code) + 2 × 45 s (chiave).
- **Prompt** (`PromptStratega`, risorsa versionata `game-core/src/main/resources/proplus/strategia/prompt-stratega-v2.md` (era v1),
  in italiano; il commento iniziale e' tolto): parte fissa = ruolo, regole chiave della mappa (verificate sull'XML:
  vittoria Asse 8 VC + una capitale, Alleati Roma + Berlino; obiettivi nazionali con i valori; USA in guerra al R3,
  URSS dal R4 o se attaccata/Londra presa), piani del file dati senza logistica (`PromptStratega.piani`: fasi,
  tappe, nomi degli indizi della firma, punti critici, operazioni, subentri, contrasta, ruoli), strumenti (operazioni
  lancia/attendi/annulla, perdita accettata, strumenti di ritardo SPENTI salvo accenderli, quando servono), paletti
  (`PromptStratega.paletti()` dai valori di `Direttive`), istruzioni (stato maggiore, rischi calcolati se la corsa lo
  chiede, cambia piano solo se fallimentare, max 3 frasi) e schema. Misurata in CI: **12.385 token** (Haiku 5.5),
  uguale per entrambe le alleanze ⇒ in cache (scritta una volta, poi letta anche tra job diversi entro 1 ora). Parte variabile = livello di Fantasia (testo per 1-5) + stato strategico JSON compatto.
- **Risposta** (`UscitaLlm`): JSON estratto dal testo (tollera blocchi di codice), schema dello stratega
  (`rischio`/`ruoli` come liste di coppie, fronte vuoto = tutti) convertito nelle direttive v1, poi
  `Direttive.valida` + paletti come per ogni decisore. `UscitaLlm.controlla` = controllo offline sullo stato (piano
  ammesso, postura, fronti, operazioni, pesi, tetto, frasi) usato dal test di qualita'.
- **Chiamate**: una per alleanza a inizio round (prima nazione Pro+ dell'alleanza, `Valutazione.inizioRound`).
  **Sincrona**: la richiesta "in background finche' non servono le direttive" non da' vantaggi qui, perche' la prima
  nazione le usa subito (acquisti) e un anticipo al turno prima userebbe uno stato vecchio di un turno nemico. Tetto
  per partita `Pro+ stratega tetto chiamate` (default 40, pannello; ogni chiamata a un fornitore conta, anche fallita).
- **Uso e costo** (`Uso`, proprieta' `Pro+ stratega uso` JSON: chiamate, errori, json_non_validi, token ingresso/
  uscita/cache letta/scritta, ms, `costo_usd`, `costo_abbonamento_usd` per Claude Code, `per_fonte`). Prezzi in
  `prezzi-stratega.json` (modificabile, con la fonte di ogni prezzo).
- **Diario**: ogni round "Stratega: <regole | file | Claude Code | Haiku | DeepSeek | Groq> - postura X, piano Y,
  <motivazione>" (anche con le regole); con lo stratega LLM "Stratega, uso della partita finora: N chiamate (...),
  T token (...), costo stimato $C" (l'ultimo round = totale della partita). Voce dello storico: `decisore.fonte`
  (non regole) e `decisore.uso` (LLM).
- **Chiavi** (`ProfiloStratega`): `<home>/.triplea-proplus/stratega.properties` (permessi solo proprietario dove il
  file system li ha; cartella spostabile con `-Dproplus.stratega.cartella`, test), chiave per fornitore, fornitore,
  modalita' preferita. Mai nelle proprieta' della partita, nel diario, nei log, nella cartella del gioco. Senza chiave
  salvata vale la variabile d'ambiente del fornitore (`ANTHROPIC_API_KEY`, `DEEPSEEK_API_KEY`, `GROQ_API_KEY`: CI).
  `chiave-stratega.txt` accanto al gioco (prima riga non commento; anche `groq=...`) importato all'apertura del
  pannello se manca una chiave per quel fornitore (riconosciuto dal prefisso `sk-ant-`/`gsk_`/`sk-`), poi il pannello
  chiede se cancellarlo; e' nel `.gitignore`.
- **Pannello** (`ProPlusSettingsDialog` + `StrategistPanel`): per alleanza riga "Stratega" (al posto di "Decisore") +
  cursore "Fantasia" (1-5, default 2, `Pro+ stratega fantasia: <alleanza>`); sezione "Stratega (LLM)": stato rilevato
  (in background: "✓ Claude Code trovato" / "✗ Claude non trovato – uso la chiave Haiku (••••1234)" / "... uso le
  regole"), fornitore, campo chiave (password) + "salvata: ••••1234", Salva / Prova connessione (chiamata minima,
  esito "✓ Connessione riuscita: Haiku risponde (1,2 s)" o il motivo) / Rimuovi, tetto chiamate. OK salva anche il
  fornitore e, se un'alleanza usa una modalita' LLM, la rende la preferita delle partite nuove.
- **Autoplay**: `--decisore <alleanza>=llm` (= Chiave API, fornitore del profilo o Anthropic, chiave da
  `ANTHROPIC_API_KEY`); `riepilogo.json` `stratega` per alleanza (decisioni, fonti, ripieghi con i primi motivi,
  cambi piano, posture, strumenti accesi, operazioni lancia/attendi/annulla, uso); riga nel `riepilogo.md`;
  `riepilogo-generale.md` sezione "Stratega LLM" (una riga per alleanza LLM con chiamate e costo per livello, totali
  per livello e per partita, VC finali medie LLM contro regole con gli stessi piani) e "Rischio effettivo medio per
  nazione" (tutte le partite Pro+); le configurazioni con decisore non regole hanno il suffisso
  "(llm)" e non si mescolano con quelle a regole. Comando `qualita <cartella> [--n 30] [--output DIR] [--fornitore
  anthropic] [--fantasia 2] [--livello stratega|ordini]` (`TestQualita`; `ordini` = ingressi
  `ordini-ingresso-R*-*.json`, prompt e controllo `UscitaLlm.controllaOrdini` degli ordini del turno): N stati `stato-R*-*.json` presi a intervalli regolari, prompt vero, %
  JSON validi al primo colpo (letto + piano ammesso + postura nota), % limitate dai paletti (tra le valide), latenza
  media, token, costo, 5 motivazioni; `qualita.md` + `qualita.json`; senza chiave esce 0 senza chiamare.
- **Paletto trasporti per alleanza** (punto a): vedi `TettoTrasporti` e `contratto-v1.md` (somma di tutti gli sbarchi
  dell'alleanza nel round, prima era per singolo sbarco).
- **Due livelli (step LLM-2)**: (a) **Stratega** = la chiamata per alleanza a inizio round (sopra); (b) **Ordini del
  turno** (`OrdiniTurno`, chiamato da `ProPlusAi.logPhase` subito dopo `Valutazione.inizioRound`, una volta per
  nazione e round): solo con modalita' LLM, nazione con PU > 0, non in `nazioni_senza_ordini` (French). Ingresso
  `Ingresso.ordiniTurno` (~3.000 caratteri), "cosa e' cambiato" calcolato contro un'istantanea salvata dopo ogni
  decisione dell'alleanza (proprieta' `Pro+ istantanea: <alleanza>`: battaglie viste, proprietari, TUV nemico e
  alleato per territorio; scritta anche con le regole se il diario e' attivo, per i file d'ingresso del test di
  qualita'). Prompt `prompt-ordini-turno-v1.md` (`PromptOrdini`, piu' corto: niente piani, le direttive sono
  nell'ingresso), schema `ordini-turno-v1` strict, stessi trasporti e fallback (`DecisoreLlm.ordini`), fusione e
  paletti in `Direttive.applicaOrdini`. Diario: "Ordini del turno <nazione> (<fonte>): bersagli ...; operazioni ...;
  tattiche ..." + motivazione, avvisi, uso; evento `ordini_turno`; file `ordini-ingresso-R<N>-<nazione>.json` e
  `ordini-R<N>-<nazione>.json`. Uso per livello (`Uso.per_livello.stratega|ordini`: chiamate, errori, token, costo),
  tetto per partita **100** (totale dei due livelli).
- **Rischio per nazione** (schema direttive v1.1, vedi `contratto-v1.md`): `Direttive.rischio(nazione, fronte)`,
  `PianoAttivo.modificatore` usa quello della propria nazione; ampiezza `ampiezza_rischio` nel file dati (1);
  `DecisoreRegole` scrive ancora v1 (golden Pro+ identico). Diario: tabella del rischio effettivo per nazione e
  fronte; storico `rischio_effettivo`; autoplay `rischio_medio` per nazione.
- **Prompt stratega v2** (`prompt-stratega-v2.md`, sostituisce v1): + ordine dei turni GER → URSS → USA → UK → ITA →
  FRA con le finestre di coordinamento (Italia → Germania quasi sicura; Germania → Italia il nemico reagisce; USA
  prima di UK), rischio per nazione, e il significato di "lancia" chiarito (il motore sbarca solo se conviene; la
  stima della perdita dei trasporti non e' un divieto), dopo che nel primo autoplay Haiku teneva Overlord in attesa 44
  volte su 46. Le stesse finestre sono nel prompt degli ordini. Niente "attacco di logoramento" ne' missioni congiunte
  (step successivo).
- **Prompt v3 / ordini v2 (step LLM-3)** (`prompt-stratega-v3.md`, `prompt-ordini-turno-v2.md`): "attendi" =
  RINVIO DELIBERATO anche a flotta pronta (finta, altro fronte, partner), da motivare; scorta e ammassamento li fa
  gia' il motore con "lancia" (tolto "aspettare la scorta"). Ingresso: per operazione `round_in_attesa` (round di
  fila in attesa: decisione strategica "attendi" non lanciata da ordini del turno, o ordini "attendi";
  `Ingresso.roundsWaiting`) e da 3 round `avviso` "operazione X in attesa da N round: motivare o lanciare".
  Dottrina di Matteo in "Come decidere" (rallentare = avanzare, difesa solo su minaccia reale, territori bonus /
  obiettivi nazionali propri, DIFENSIVA solo con rischio concreto). Ingresso `obiettivi_nazionali`
  (`Ingresso.obiettiviNazionali`: obiettivi della alleanza o della nazione con valore in PU per turno, territori
  richiesti/tenuti/mancanti, solo quelli definiti da proprieta' di territori e a <= 3 conquiste; quelli con condizioni
  composte, es. Germania "Novgorod o Volgograd o Russia", non compaiono).
- **Modello alternativo** (solo autoplay): `ClientApi.MODEL_PROPERTY` (`proplus.stratega.modello`) / `--decisore
  Allies=llm:claude-sonnet-5-5`; nome nel diario dalla famiglia del modello ("Sonnet"), prezzo dal suo ID in
  `prezzi-stratega.json` (Sonnet 5.5 $2/$10 per MTok, cache letta 0,20, scrittura 1h 4,00; ID e prezzi dalla
  documentazione ufficiale Anthropic). Non usato per i giocatori.

## Ablazione (step ABLAZIONE)

Interruttori on/off dei componenti Pro+ per misurare quanto vale ciascuno contro Hard. **Default = tutto acceso =
comportamento di prima** (nessuna proprieta'). Proprieta' della partita `Pro+ ablazione: <alleanza>` = id separati da
virgola, oppure `nudo` (tutti); id sconosciuti rifiutati da `Ablazione.parse`/`set` (in un salvataggio sono ignorati).
Letta a ogni uso (`Ablazione.attivo`, cache per testo). Autoplay: `--ablazione Axis=rallentamento+rischio_fronte`. Nessun
pannello (solo autoplay/test).

| Id | Componente | Dove si spegne | Spento = |
|---|---|---|---|
| `piano` | stato maggiore (piani, fasi, obiettivi, guerre, posture, valutazione, ordini) | `PianoAttivo.of` vuoto; `ProPlusAi.logPhase` salta fixPlan/Valutazione/OrdiniTurno; acquisti delle operazioni e caccia saltati | nessun piano (come senza file di strategia) |
| `rallentamento` | postura RALLENTAMENTO | `Contromosse.statoStrategico` | corsa pari ⇒ OFFENSIVA, nessun contro-obiettivo |
| `strumenti_ritardo` | blocchi, ritirata, blocco navale, caccia | `PianoAttivo` (tattiche nulle) | spenti qualunque decisore (con le regole lo sono gia') |
| `rischio_fronte` | modificatore di rischio per fronte | `PianoAttivo.modificatore` = 0 | ogni fronte al livello del cursore (DIFENSIVA −1 resta) |
| `bersagli_flotta` | obiettivi `flotta` del piano (A/B/C R1-2: flotta British) | `PianoAttivo` (obiettivi) | nessun obiettivo flotta, il resto invariato |
| `trasporti_sbarco` | regola Pro+ dei trasporti dopo lo sbarco (`TrasportiSbarco`) | `checksLandingTransports`/`unloadZone`/`keepsLandingWithExposedTransports` | regola "transports exposed" di Hard |
| `soste_sicure` | soste sicure e scorta delle operazioni anfibie | `OperazioniAnfibie.safety` | ogni zona sicura, nessuna scorta richiesta (il rientro resta) |
| `tetto_trasporti` | paletto 30 TUV per alleanza/round | `TettoTrasporti.residuo` | nessun tetto (con le regole la perdita accettata e' 0: nessun effetto) |
| `logistica_acquisti` | ordini d'acquisto del piano + acquisti delle operazioni | `purchaseOrders` | acquisti di Hard |
| `ammassamento` | ammassamento del piano | `stagingOrders` | non combattimento di Hard |
| `operazioni_anfibie` | operazioni anfibie del piano | `PianoAttivo` (operazioni) | nessuna operazione |
| `testa_di_ponte` | testa di ponte e stesso bersaglio | `keepsBridgehead`, `dropsLanding` | regole di Hard |
| `victory_city` | VC nei valori e nella priorita' | `valuesVictoryCities`, `hasVictoryCityWinCondition`, `attackPriorityVictoryCityWeight` (con `ProPlusTuning.attach`) | come Hard |
| `soglie_rischio` | soglie d'attacco del cursore e per bersaglio | `attackWinPercentage`, `attackMinWinPercentage`, `targetAttack*`, `attackWinPercentageCeiling` | 90/65 di Hard (dadi normali) |
| `non_conviene` | regole 2d "tenuto da Pro+" | `keepsAttackNotWorthIt`, `keepsLandingWithExposedTransports` | regole di Hard |
| `guarnigione_capitale` | guarnigione 25% | `capitalGuardThreshold` | nessuna |
| `minaccia_reale` | solo nemici reali (3c) | `realEnemies`, `garrisonNeeded` | tutti i non alleati, presidi sempre |
| `scramble_sbarchi` | controllo scramble (Hard Beta) | `checksLandingScramble` | Hard |
| `strafe_anfibio` | scarto degli strafe anfibi | `dropsAmphibiousStrafe` | mai |

- `ProPlusTuning.attach(ProData)` (chiamato da `ProPlusAi` dopo `super`): i metodi di `ProTuning` senza `ProData`
  (VC, scramble) leggono gli interruttori della partita/nazione del `ProData` proprietario; senza proprietario = acceso.
- **"Pro+ nudo" = Hard** (`ai/pro/NudoHardTest`): un turno intero (piano d'attacco della simulazione d'acquisto, acquisto
  con `SeededPurchaseChoice`, combattimento, non combattimento) con dadi seminati, in cui OGNI risposta di
  `ProPlusTuning` nudo e' confrontata con quella di `ProTuning.DEFAULT` alla stessa domanda (proxy dell'interfaccia):
  0 differenze su >1000 domande per Asse e Alleati; con tutto acceso le differenze ci sono (controllo). Il confronto
  letterale di due turni NON e' un test affidabile: la stessa Hard, ripetuta sulla stessa partita nella stessa JVM dopo
  altri turni, cambia piano d'attacco 8 volte su 8 (ordine di insiemi hash di oggetti nuovi); misurato scrivendo il
  test, prima versione fallita una volta per questo.

## Operazioni congiunte (step PROVA DI VALORE)

Prova di valore del coordinamento d'alleanza: due operazioni **scritte a mano** (bersaglio e ruoli fissi, niente LLM, niente
pianificatore generale), sopra Pro+ "nudo". **Spente di default**: si accendono solo con la proprieta' della partita
`Pro+ operazione congiunta: <alleanza>` = id (`OperazioneCongiunta.set`, autoplay `--operazione`); nessun pannello.
Hard identica: unico hook nuovo nelle classi Pro `ProTuning.combatHeldUnits` (default `Set.of()`), applicato in
`ProCombatMoveAi` subito dopo `populateAttackOptions` (`ProMyMoveOptions.removeUnits`, no-op con insieme vuoto).

**Verifiche di regola** (codice + XML `ww2eur40_2nd_edition.xml`, fatte prima del codice):
- Atterraggio aerei: `AirMovementValidator.canLand` vieta solo i territori di terra **conquistati nel turno in corso**
  (`BattleTracker.wasConquered`); il `BattleTracker` si azzera a fine turno di ogni nazione (`AbstractEndTurnDelegate`:
  `getBattleTracker().clear()`). Quindi un territorio preso da un alleato **prima, nello stesso round** e' un normale territorio
  alleato: gli aerei UK possono atterrare in Normandy presa dagli USA nello stesso round; quelli della nazione che lo conquista
  no (stesso turno). Aerei su portaerei alleate: ammessi (`Allied Air Independent` assente = falso ⇒ caccia alleati come carico
  della portaerei, `TransportTracker`), difendono la flotta; aerei a terra coprono le zone di mare adiacenti con lo scramble da un territorio con
  aeroporto (`Scramble Rules In Effect`, `Scramble To Sea Only` veri). Un aereo non puo' restare in una zona di mare senza portaerei.
- Ordine di turno (XML, `<step>`): Germans, Russians, Americans, British, Italians, French ⇒ GER apre e ITA chiude nello stesso
  round (in mezzo RUS, USA, UK: **il Regno Unito puo' rinforzare l'Egitto tra le due tappe**); USA apre e UK chiude nello stesso
  round **senza turni dell'Asse in mezzo**.
- **USA neutrali** con Germania e Italia e **non alleati** con UK a inizio partita: guerra possibile dal **R4**
  (`conditionAttachmentTurn4OrHigher`) o prima se l'Asse dichiara guerra; prima della guerra divieto di movimento in 65, 66, 85,
  86, 88, 90, 103, 106, 107, 116, 117, 120, 122 Sea Zone (`movementRestrictionTerritories`) ⇒ nessuna rotta 101 → 110 prima della
  guerra. Rotta 101 → 102 → 103 → 104 → 110 = 4 zone = 2 turni ⇒ esempio R4 preparazione, R5 posizionamento, R6 esecuzione.
- "France" (Parigi) **non ha coste**: il bersaglio dello sbarco e' **Normandy Bordeaux** (110 e 105 Sea Zone).
- Egitto (Cairo, VC): confina con Alexandria, Trans-Jordan, Anglo Egyptian Sudan, 81 e 98 Sea Zone; **non con Tobruk** (Libya –
  Tobruk – Alexandria – Egypt). Raggiungibile dai tedeschi: **aerei** (da Western Germany un caccia arriva a Tobruk in un turno, 4
  zone; da Tobruk/Libya colpisce l'Egitto e rientra), **trasporti italiani** (unita' tedesche caricate nel turno tedesco, spostate
  nel turno italiano, sbarcate nel turno tedesco dopo: 2 round, regola gia' verificata in OPERAZIONI ANFIBIE), via terra solo dalla
  Libia/Tobruk (unita' tedesche in Africa = solo con i trasporti italiani). **Trasporti tedeschi propri: non praticabile**
  (fabbriche/porto solo sul Mare del Nord, Gibilterra britannica). Obiettivo nazionale tedesco +5: almeno 1 unita' di terra
  tedesca in Egypt chiunque lo controlli (`conditionAttachment_Germans_4_unit_presence`). Nessuna regola rende impossibile le due
  operazioni; per l'Egitto la "unita' tedesca in Egypt" e' possibile solo con unita' tedesche gia' in Africa (non nella prova:
  in nudo nessuno le porta).

**Dati** (`operazioni-congiunte.json`, valori scelti, NON tarati): per operazione `bersaglio`, `apre`, `chiude`, `raccolta_apre` /
`raccolta_chiude` (dove si radunano: aerei tedeschi Tobruk/Libya/Alexandria; truppe UK/USA United Kingdom), `zona_raccolta`
(Francia: 110 Sea Zone), `accesso` (Egitto: Alexandria, priorita' d'attacco per l'Italia mentre si prepara), `porto` (navetta:
Southern Italy 97/95 → Tobruk 96 per l'Italia; Eastern United States 101 → United Kingdom 110 per gli USA), `aerei_apre` (4),
`round_min`/`round_max` (Egitto 2-6, Francia 5-9), `trasporti` (USA 4, UK 2), `guerra_da_round` (USA 4), `riserve` (acquisti
obbligati per nazione: Italia 2 terra; USA 1 trasporto + 3 terra, quota 50%; UK 1 trasporto + 2 terra, quota 30%), `valore` 25
(PU del bersaglio nel valore atteso), `tetto_perdita` 40 TUV, `tolleranza_difensori` 0,25, `soglia_chiusura` 50%, `max_rinvii` 2.

**Meccanica** (`OperazioniCongiunte`, solo partita reale, mai nelle simulazioni; chiamata da `ProPlusAi` prima della mossa di Hard
della fase; le unita' mosse/tenute vanno a `heldUnits` (non combattimento) e `combatHeldUnits` (combattimento)):
- **Avvio** (acquisto del primo turno di una nazione dell'operazione): round obiettivo dalla fattibilita', poi fisso: Egitto =
  1 + max(round degli aerei tedeschi alla raccolta (2° aereo piu' vicino), round delle truppe italiane accanto al bersaglio:
  distanza via terra − 1, +1 se un territorio di accesso e' nemico, **0 se trasporti italiani in portata possono sbarcare**);
  Francia = round di guerra possibile + traversata (zone / 2). Limitato a `round_min`-`round_max`.
- **Stati**: PREPARAZIONE (round < obiettivo − 1), POSIZIONAMENTO (obiettivo − 1), ESECUZIONE (obiettivo), COMPLETATA, ANNULLATA.
- **Riserve**: `ProPlusTuning.purchaseOrders` restituisce gli acquisti obbligati della nazione (trasporti solo se sotto
  `trasporti`) finche' round < obiettivo; il non combattimento porta le riserve alla raccolta: aerei tedeschi verso Tobruk/Libya
  (max `aerei_apre`, territorio sicuro: win% nemica ≤ 40 = 100 − minima Equilibrato), truppe italiane verso il territorio di
  raccolta piu' vicino al bersaglio, navetta dei trasporti (carico al porto solo se esiste una sosta sicura, sosta piu' lontana
  sicura con le navi da guerra della zona come scorta, scarico all'arrivo), flotta riunita nella zona di raccolta (trasporti +
  navi da guerra entro 2 zone, se la zona e' sicura). In POSIZIONAMENTO le unita' gia' in raccolta restano fuori dagli attacchi di
  Hard (`combatHeldUnits`).
- **Tappa 1** (chi apre, combattimento del round obiettivo): attaccanti = unita' in portata secondo le opzioni d'attacco di Hard
  (aerei solo dove possono atterrare) + sbarco dalla zona di raccolta (carico dal territorio di raccolta sui trasporti propri in
  zona; dalla capitale solo se resta sotto il 25%); stima con ritirata degli aerei se solo aerei; difensori residui stimati +
  rinforzi nemici dei turni in mezzo (opzioni di difesa nemiche di Hard); attaccanti stimati di chi chiude (opzioni alleate di Hard
  + portata propria a movimento pieno + sbarchi possibili). **Soglia d'alleanza**: presa = p1 + (1 − p1)·win2, valore atteso =
  presa × valore + swing TUV tappa 1 + (1 − p1) × swing tappa 2; esegue se valore atteso > 0 e perdita attesa ≤ tetto (anche con
  win% della battaglia bassa). Bersaglio senza difensori ⇒ tappa 1 "non necessaria" (conta come avviata). Bersaglio gia'
  dell'alleanza ⇒ **IN ATTESA** (round obiettivo +1 senza contare un rinvio) fino a `round_max`, poi ANNULLATA "superata".
- **Tappa 2** (chi chiude, stesso round): condizione (`condizioneTappa2`): difensori residui ≤ stima × (1 + tolleranza) (oppure
  win% ≥ 80), TUV perso nella tappa 1 ≤ tetto (registri di battaglia), win% ≥ `soglia_chiusura`, almeno un attaccante (stima con
  gli sbarchi che Hard potrebbe fare). Se ok: prima **le mosse dell'operazione** (unita' in portata secondo Hard + sbarco dalla
  zona di raccolta: carico dal territorio di raccolta e assalto nello stesso turno), poi **il combattimento di Hard forzato** sul
  bersaglio per le altre unita' (risposte dell'operazione: priorita' +1000, soglia minima = soglia di chiusura, attacco tenuto
  anche "non conviene" / trasporti esposti: `KEPT_BY_OPERATION`), cosi' usa anche sbarchi e bombardamenti di Hard. Scoperta: il
  combattimento di Hard britannico a volte non vede lo sbarco UK → 110 → Normandy ("fuori portata": prova locale seme 207 R8,
  causa non verificata) — per questo le mosse le fa prima l'operazione; con navi nemiche nella zona (3 sottomarini tedeschi in 110,
  seme 207 R6) lo sbarco e' impossibile in quel turno e l'operazione rinvia. Se nessuno attacca davvero (registri di battaglia) ⇒ rinvio. Se il bersaglio e' gia' preso da chi apre: rinforzo nel non combattimento (truppe sbarcate dalla zona di
  raccolta, fino a 2 aerei che atterrano). Condizione non rispettata ⇒ **rinvio** di un round (max `max_rinvii`, entro
  `round_max`) altrimenti ANNULLATA.
- **Esito**: preso/non preso nel non combattimento di chi chiude (COMPLETATA), tenuto dopo 1 e 2 round (turno di chi apre);
  Egitto: un'unita' di terra tedesca entra in Egypt se puo' (obiettivo nazionale).
- **Diario**: righe "Operazione X: ..." con i numeri (avvio con fattibilita', stato, riserve con le mosse, tappa 1 con attaccanti,
  win%, perdita attesa, residui, rinforzi, stima tappa 2, presa stimata, valore atteso; tappa 2 con residui/stimati/tollerati,
  TUV perso, win%; rinvio/attesa/annullamento con il motivo; presa, rinforzo, completata, tenuta); JSON `operazione_congiunta`
  (stessi numeri). Stesso elenco di eventi nello stato salvato (letto dall'autoplay anche senza diario).
- **Contatore di controllo** (`ControlloTuning`): `ProPlusAi` costruisce `ProData` con un proxy di `ProTuning` che a ogni domanda
  chiama Pro+ e `ProTuning.DEFAULT` sugli stessi argomenti e conta per round domande, differenze e risposte dell'operazione
  (segnate da `ProPlusTuning.operationAnswer`); restituisce sempre la risposta di Pro+. Salvato nelle partite con il lato nudo
  (`Pro+ controllo nudo: <nazione>`, fine di ogni fase). `ProPlusTuning.unwrap` al posto degli `instanceof ProPlusTuning`.
- Test: `ai/pro/OperazioniCongiunteTest` (definizioni e interruttore, stato e round obiettivo, riserve negli acquisti con acquisto
  vero, condizione tappa 2, flag spento = Hard con contatore a 0 su un turno intero, operazione accesa: 0 differenze fuori
  dall'operazione, `combatHeldUnits` di Hard vuoto).

### Variante v2: presa e tenuta (step PROVA2)

Diagnosi della prova di valore (run 42673273717): si PRENDE prima ma NON si TIENE (Egitto all'Asse R3 80% contro 40% del nudo,
R12 9% contro 14%; Normandy tenuta 2 round 12/27). La v2 **sostituisce** la v1 per gli id `egitto` e `francia` (la v1 si
riproduce dal commit 428885d); le definizioni hanno `tenuta` (assente = comportamento v1, `Tenuta.NESSUNA`).

**Dati** (`operazioni-congiunte.json` versione 2, valori scelti, NON tarati): `tenuta.round` 2 (round da tenere dopo la presa:
2 = due turni di ogni nemico), `soglia_rinforzi` 70 (tenuta stimata sotto cui partono rinforzi e riserve), `soglia_ritirata` 5
(a o sotto: presidio lasciato a Hard e niente rinforzi inutili), `aerei_copertura` 2 (aerei per nazione che atterrano nel
bersaglio), `quota_acquisti_nemici` 0,5 (meta' dei PU nemici spesi per il contrattacco: il resto va su altri fronti),
`riserve` 2 (unita' di terra obbligate negli acquisti). Francia: `bersaglio_finale` "France" (Parigi).

**A) Lancio con contrattacco atteso** (tappa 1, punto di decisione di chi apre; anche per la tappa su Parigi):
- contrattacco = unita' nemiche che possono colpire il bersaglio contato come gia' dell'alleanza (`ProTerritoryManager.populateEnemyAttackOptions`
  con il bersaglio tra i "cleared", unita' max + anfibie, bombardamento) **+ acquisti possibili** (`enemyPurchases`): per ogni nemico in
  guerra, fabbriche proprie entro 2 mosse di terra dal bersaglio, capacita' = produzione del territorio, unita' di terra con miglior
  attacco/PU che arriva al bersaglio da li', entro `quota_acquisti_nemici` dei PU attuali (unita' temporanee, mai sulla mappa);
- presidio = sopravvissuti di terra della tappa 2 (o 1) + unita' di chi chiude in portata non usate nell'attacco; se la "corsa media" del
  calcolatore tiene solo aerei (la fanteria muore per prima) almeno l'unita' di terra piu' forte (la presa richiede un'unita' di terra);
- tenuta stimata = 100 − win% del contrattacco contro il presidio;
- **valore d'alleanza** = valore × presa stimata × tenuta − perdite attese (tappa 1 + tappa 2 se la 1 non prende + presidio perso con la
  tenuta) (`valoreAlleanza`, pubblico e testato). Si lancia solo se > 0 (e perdita tappa 1 entro il tetto); altrimenti rinvio (stesso
  meccanismo, max 2 rinvii) con motivo "contrattacco atteso: tenuta stimata X%, valore d'alleanza V <= 0" quando senza contrattacco
  sarebbe stato positivo. Bersaglio senza difensori: stesso conto con il presidio = truppe di chi chiude. Bersaglio gia' dell'alleanza
  (preso da Hard) al round obiettivo: entra direttamente in TENUTA ("preso senza operazione").
- Diario e JSON della tappa 1: `tenuta_stimata`, `contrattacco` (+ TUV), `contrattacco_acquisti` (+ TUV), `presidio`, `valore_alleanza`,
  `valore_senza_contrattacco`.

**B) TENUTA** (`Stato.TENUTA`, dopo la presa al posto di COMPLETATA; `tenuta_bersaglio`, `tenuta_dal`):
- presidio bloccato: unita' di terra della nazione nel bersaglio in `combatHeldUnits` e `heldUnits` (Hard non le muove), salvo ultima stima
  ≤ `soglia_ritirata` ("presidio lasciato a Hard");
- non combattimento di ogni nazione dell'operazione: stima della tenuta (contrattacco come sopra contro i difensori alleati presenti), poi
  se sotto `soglia_rinforzi`: sbarco dalla zona di raccolta (Francia), unita' di terra entro 2 mosse in territorio alleato (non dalla
  capitale a rischio), poi fino a `aerei_copertura` aerei che possono atterrarvi (le regole: non nel territorio conquistato nello stesso
  turno dalla stessa nazione; il validatore delle mosse rifiuta il resto), fermandosi quando la stima arriva alla soglia. Se nemmeno con
  tutte le unita' in portata la stima supera `soglia_ritirata`: nessun rinforzo ("rinforzi inutili"). Navetta USA e flotta in 110
  continuano; le truppe in raccolta non sono piu' tenute (solo trasporti e presidio). Evento `stima_tenuta` (prima/dopo, contrattacco,
  acquisti, difensori, rinforzi); `ultima_stima_tenuta` salvata;
- acquisti: con `ultima_stima_tenuta` < `soglia_rinforzi`, `riserve` unita' di terra obbligate (tipi di terra delle riserve), piazzate prima
  nel bersaglio (se ha una fabbrica) poi nel piazzamento della nazione, ammassate verso il bersaglio;
- fine: a inizio turno di ogni nazione, bersaglio non dell'alleanza ⇒ **FALLITA** (`tenuta_esito` fallita, `tenuta_persa_round`); al turno di
  chi chiude, dopo `tenuta.round` round ⇒ **COMPLETATA** (`tenuta_esito` completata). Tappa 2 eseguita senza presa ⇒ FALLITA ("non preso").
  In tutti gli stati finali le unita' tornano a Hard.

**C) Francia: testa di ponte.** Normandy tenuta `tenuta.round` round ⇒ `testa_di_ponte_tenuta`, l'operazione resta in TENUTA su Normandy;
da li' a ogni combattimento USA la tappa 1 su France con la logica di A (chiavi con prefisso `finale_`: `finale_tappa1_round`,
`finale_avvii`, `finale_presa`, `finale_tentativi_valutati`, ...; eventi con `fase` = `finale`), UK la tappa 2 nello stesso round
(`forzaBersaglio` riconosce anche il bersaglio finale). Non giustificata ⇒ `rinvio_finale` senza limite: si continua a tenere Normandy.
Parigi presa ⇒ TENUTA su France per `tenuta.round` round, poi COMPLETATA; Normandy o Parigi persa ⇒ FALLITA.

**D) Bug "Hard britannico non vede lo sbarco UK → Normandy" — causa trovata (codice dell'operazione, non Hard).** Riproduzione locale
(seme 207, commit 65ebfd7): al R6 gli USA rinviano la tappa 1 ⇒ round obiettivo R7 ⇒ nello **stesso R6** il Regno Unito risultava in
"posizionamento" (round = obiettivo − 1) e `combat()` metteva in `combatHeldUnits` le unita' in raccolta (3 artiglierie, 4 fanterie, 1
fanteria meccanizzata in United Kingdom, 2 trasporti in 110): il combattimento di Hard vedeva "Normandy Bordeaux: win% max 0% < soglia
minima" mentre l'operazione stimava la tappa 2 all'86% con quelle stesse unita'. Correzione: `rinvio_round` salvato da `postpone`; nel round
del rinvio il posizionamento non trattiene nulla (evento `posizionamento_libero`).

## Operazioni decise da LLM (step PROVALLM)

Causa misurata in [prova2]: la formula v2 non sa prevedere cosa fara' DAVVERO il nemico (stima contro il massimo teorico, tenuta stimata ~1%
→ reale 52%), quindi non sa quando lanciare. Qui un LLM decide **solo** nei punti dove decideva la formula; esecuzione, presidio, rinforzi,
ritirata restano del motore. **Spento di default** (proprieta' `Pro+ operazione decisore: <alleanza>` assente = formula; nessun pannello).
- **Punti** (`OperazioniCongiunte.decide`, `DecisioneOperazione.Punto`): `tappa1` di chi apre (anche bersaglio senza difensori e tappa su
  Parigi, prefisso `finale_`): lancia/rinvia/annulla; `tappa2` di chi chiude: procedi/rinvia/annulla; `tenuta` (non combattimento di ogni
  nazione dell'operazione, solo con stima del motore < `soglia_rinforzi` 70%): tieni (rinforzi del motore anche se la formula li direbbe
  "inutili") / ritira (niente rinforzi, presidio a Hard al combattimento successivo, `tenuta_decisione_<nazione>`). `annulla` sul bersaglio
  finale = `finale_annullata` (niente piu' Parigi, la testa di ponte resta). Nessuna chiamata se la tappa e' oltre il tetto di perdita o
  senza attaccanti (paletti rigidi, decide la formula).
- **Ingresso** (`OperazioniCongiunte.stato`, contratto v1.2 in `proplus/strategia/contratto-v1.md`): numeri della tappa, contrattacco
  massimo per origine + acquisti per fabbrica, `tenuta_per_impegno` (25/50/75/100%), formula v2, `storico_nemico` (`StoricoNemico`: a fine
  turno di una nazione dell'operazione, solo con LLM acceso, unita' nemiche in portata dei territori presi nel turno (max 4) e del bersaglio;
  al turno dopo della stessa nazione: entrate o morte attaccandoli = impegnate, spostate altrove (dove), ferme; ripreso/attaccato; proprieta'
  `Pro+ operazione storico: <id>`), `priorita_nemico` (territori di valore del nemico sotto pressione: TUV alleato entro 2/3 contro difesa),
  VC e reddito. File `operazione-ingresso-R<N>-<nazione>-[finale_]<punto>.json` nel diario.
- **Prompt** `prompt-operazione-v1.md`: operazioni a tappe e ordine dei turni, perdite di una nazione accettabili se convengono all'alleanza,
  stimare la risposta REALE (storico, priorita', curva per impegno, distanza), il dato misurato della prova2 (fasce di calibrazione della
  formula), paletti, schema strict. `prob_tenuta_stimata` = bersaglio dell'alleanza all'inizio del turno di chi chiude nel round dopo.
- **Modello**: Sonnet 5.5 (`claude-sonnet-5-5`, configurabile con `llm:<modello>`), Messages API `2026-10-21`, `effort: low`, output
  strutturato. **Temperatura non impostabile**: dalla versione API 2026-10-21 `temperature`/`top_p`/`top_k` danno errore 400 su tutti i modelli
  (verificato su platform.claude.com, 9 nov) ⇒ "temperatura bassa" non applicabile, solo prompt deterministico + effort low.
- **Paracadute** (`DecisoreOperazione.decidi`): errore/timeout (45 s, 2 tentativi), risposta non valida, tetto 80 chiamate, budget della
  partita (`Pro+ operazione budget usd`, default 1 USD; si chiama solo se speso + max(0,03, 1,5 × costo medio) ≤ budget) ⇒ formula, con il
  motivo. Uso in `Pro+ operazione uso` (chiamate, errori, risposte non valide, token, costo, ripieghi per motivo). Chiave: profilo utente o
  `ANTHROPIC_API_KEY`, solo nell'header.
- **Diario**: "Operazione X, decisione <punto> su <bersaglio> (<fonte>): AZIONE, tenuta stimata dall'LLM N% (motivazione) - formula: azione,
  M%; stato: <riassunto>" + evento `decisione_operazione`; record in `decisioni` del registro con `prob_llm`, `prob_formula`, azioni, ripiego,
  costo, e `esito_reale` (bersaglio dell'alleanza all'inizio del turno di chi chiude nel round dopo; `settleDecisions`).
- Prezzi verificati (platform.claude.com, 9 nov 2026): Sonnet 5.5 $2 ingresso / $10 uscita / cache 5 min $2,50 / 1 h $4 / lettura $0,10 per
  MTok, nessun sovrapprezzo di contesto lungo; Haiku 5.5 $0,10/$0,50 (fino a 100K). Corretto `prezzi-stratega.json` (lettura cache Sonnet era
  0,20).
- Test: `ai/pro/OperazioniLlmTest` (chiamate simulate): parsing e schema, ripiego su risposta non valida/timeout/budget, nessuna chiamata
  col flag spento, stato con storico del nemico, tieni/ritira nel motore, esito reale salvato.

## Stratega LLM completo (step STRATEGA LLM)

Decisione di Matteo (dopo PROVALLM): la misura principale diventano le partite giocate da Matteo; l'LLM decide COSA/PERCHE' con
leve vere (operazioni, rinforzi), il motore calcola ed esegue (COME), Hard fa il resto; le manopole restano a Hard ("nudo") e
l'LLM NON le controlla. Voce giocatore **"Pro+ Stratega LLM (Europe 1940)"** (`ProPlusStrategaAi extends ProPlusAi`); le voci
esistenti non cambiano (nessuna proprieta' nuova senza la voce, `OperazioneCongiunta.tutte` vuota, nessuna chiamata).
- **Registrazione** (`Stratega.registra`, in `initialize` e a ogni acquisto): nazione nella proprieta' `Pro+ stratega llm nazioni:
  <alleanza>`; alleanza in `Pro+ ablazione` = `nudo` (attenzione: vale per TUTTA l'alleanza: una nazione "Pro+ (AI)" della stessa
  alleanza diventa nudo); `Pro+ operazione decisore: <alleanza>` = `llm:<modello>` (Sonnet 5.5, `Pro+ stratega llm modello`);
  tetto `Pro+ stratega llm budget usd` = profilo utente (`stratega_llm_tetto_usd`, campo "Tetto Stratega LLM" del pannello,
  default 2 $ da `stratega-llm.json`), lo stesso valore in `Pro+ operazione budget usd`. `chiave-stratega.txt` accanto al gioco
  importato nel profilo all'inizio della partita (senza aprire il pannello; il file non viene cancellato).
- **Operazioni dinamiche**: definizioni nello stesso formato di `operazioni-congiunte.json`, salvate nella proprieta' `Pro+
  stratega operazioni: <alleanza>` (+ `Pro+ stratega operazioni presenti` = controllo rapido), id `stratega-<tipo>-R<n>-<bersaglio>`;
  `OperazioneCongiunta.tutte(data, player)` = operazione scritta a mano accesa (solo autoplay) + dinamiche della nazione. I punti
  d'ingresso di `OperazioniCongiunte` (aggiorna, acquisti (ordini uniti, quota = la massima), combattimento, non combattimento,
  guerra, accesso, bersaglio forzato) iterano su tutte; `ProPlusAi.playJointOperation` le gioca una dopo l'altra (dati
  reinizializzati, unita' gia' tenute escluse). Con una sola operazione il comportamento e' identico a prima.
- **Tipi** (costruiti sulla meccanica v2, niente riscrittura): **offensiva** (apre = indebolisce, chiude = prende nello STESSO round;
  chi apre gioca prima nell'ordine dei turni; se chi apre colpisce con aerei `aerei_apre` + raccolta aerei entro 2 dal bersaglio),
  **sbarco** (zona di mare confinante con bersaglio e con una terra dell'alleanza = raduno/carico; trasporti + terra nelle riserve;
  `bersaglio_finale` = bersaglio successivo facoltativo tra i confinanti), **tenuta** (territorio proprio minacciato: il registro
  parte in TENUTA, presidio bloccato, rinforzi sotto 70%, COMPLETATA dopo `durata_tenuta` round al turno di chi chiude, FALLITA se
  perso), **rinforzo** (una nazione nel territorio di un alleato minacciato, poi come tenuta). Round successivi tra le tappe NON
  supportati (vedi problemi aperti). `germanPresence` (regola Egitto) spenta per le dinamiche.
- **Candidati** (`StrategaCandidati.calcola`, inizio round, max 8, al massimo 3 per tipo, uno per bersaglio e tipo): conquiste =
  territori nemici con valore (produzione + 10 VC + 10 capitale) raggiungibili entro `orizzonte_round` 3 dalle coppie di nazioni
  dello Stratega in guerra col proprietario (stima rapida delle tappe `estimateAttackBattleResults`: win%, perdita, difensori residui,
  presa); tenute/rinforzi = territori dell'alleanza con valore >= 2 e nemici di TERRA in portata, tenuta al 50% < 80 e al 100% < 95.
  Per gli 8 scelti: `presidio_atteso`, `contrattacco_massimo` per origine + acquisti per fabbrica e `tenuta_per_impegno` 25/50/75/100%
  (`OperazioniCongiunte.valutaTenuta`, stessi numeri dei punti di decisione). Lettura dell'avversario: TUV nemico per fronte del file
  di strategia con variazione dal round prima (`Pro+ stratega llm lettura: <alleanza>`), minacce a capitali/VC proprie, storico del
  nemico per tipo di bersaglio (terra / costa-sbarco / capitale, da `StoricoNemico` delle operazioni dello Stratega).
- **Livello strategico** (`Stratega.inizioTurno`, acquisto della prima nazione dello Stratega dell'alleanza nel round, proprieta'
  `Pro+ stratega llm round: <alleanza>`): prima controlla chiave/tetti (`trasporto()`: senza chiave nessun candidato calcolato),
  poi candidati + stato → Sonnet (`PromptStrategaV4`, contratto 1.3 in `contratto-v1.md`) → `StrategaDecisione.leggi` → applicazione
  con i vincoli del motore (max 3 operazioni attive, un bersaglio una sola operazione, tetto di perdita <= 80, durata <= 4, riserve
  <= 30% dei PU per nazione, guarnigione capitale del motore) e rifiuti con motivo; una sola proposta fuori lista. Portafoglio in
  `Pro+ stratega llm portafoglio: <alleanza>` (operazioni con stima e motivazione, previsioni per round con `verifica_round` ed
  `esito_reale`, `rifiutate`, `round_decisi`, `round_senza_llm`); operazioni finite tolte dalla lista dinamica a inizio round.
  Tetto chiamate strategiche 30/partita; uso in `Pro+ stratega llm uso` (stesso formato di `Pro+ operazione uso`).
- **Ordini del turno** = punti di decisione esistenti (tappa1/tappa2/tenuta, `DecisoreOperazione`) con `tipo_operazione`
  nell'ingresso ⇒ `prompt-ordini-turno-v3`. **Scostamento dalla richiesta**: non c'e' una chiamata separata a inizio turno della
  nazione; la decisione procedi/rinvia/tieni/ritira arriva nel momento in cui il motore ha i numeri (combattimento per le tappe,
  non combattimento per la tenuta), come in PROVALLM. I "rinforzi prioritari" sono nel livello strategico (territori con peso 1-3
  → ammassamento del non combattimento, il motore sceglie le unita').
- **Paracadute** = Hard: senza chiave, errore, timeout, risposta non valida, tetto chiamate o tetto $ (strategico + ordini insieme:
  `DecisoreOperazione.costoAltriLivelli`) ⇒ nessuna operazione nuova; nei punti di decisione delle operazioni dello Stratega rinvia /
  ritira (non la formula, `ripiego_hard`). Avviso UNA volta per partita e nazione nel log di gioco: "Stratega LLM non disponibile:
  gioco con le regole (<motivo>)" (`Pro+ stratega llm avviso`).
- **Visibilita'**: a fine turno (dopo il piazzamento) di ogni nazione dello Stratega un commento nella cronologia del gioco
  (`IEditDelegate.addComment`, ammesso nel turno del giocatore senza modalita' modifica) "Stratega LLM <nazione>: <operazioni
  attive [nazioni]: stato>" (niente stime ne' motivazioni) + "Stratega LLM: <operazione>: COMPLETATA/FALLITA/ANNULLATA" alla fine.
  Diario dello Stratega SEMPRE scritto (anche col diario Pro+ spento) nella cartella della partita del diario: `stratega.txt`,
  `stratega.jsonl`, `stratega-riepilogo.json` (riscritto a ogni round/turno).
- **Prezzi** (verificati su platform.claude.com il 10/11/2026): Sonnet 5.5 $2 / $10, cache 5 min $2,50, 1 h $4, lettura $0,10 per MTok
  (gia' in `prezzi-stratega.json`); `temperature`/`top_p`/`top_k` = errore 400 dalla versione 2026-10-21 (non inviati), `effort` in
  `output_config.effort` (low).
- **Autoplay**: `--tipo <alleanza>=stratega` (tetto della partita = `--budget-operazioni`); `riepilogo.json` `stratega_llm`
  (= `stratega-riepilogo.json`); sezione "Stratega LLM: controllo [smoke]" (`ConfrontoSmoke`). Prove locali senza rete:
  `JAVA_OPTS=-Dproplus.stratega.simulato=true` (modello finto: avvia i primi 2 candidati, procedi/tieni).
- Test: `ai/proplus/StrategaLlmCompletoTest` (13, chiamate simulate), `HeadedPlayerTypesTest.proPlusStrategaLlmIsListedAfterProPlusAndInstantiable`.
- **Perche' annulla** (step ANALISI ANNULLAMENTI, `proplus/analisi/annullamenti-smoke-42775993327.md`): 56 annullate su 93; 82% artefatti
  (bersaglio preso da Hard prima delle tappe 15, rinforzi con tenuta "con rinforzi" gonfiata nel candidato 18, forze della tappa
  insufficienti 7, raccolta/flotta 4, candidato sparito 2), 5% ripensamento dell'LLM, 12,5% giustificati; offensive davvero eseguite 3/49
  (le altre "eseguite" sono prese di Hard senza operazione). Correzioni proposte (non fatte) nel documento.

## Coerenza delle stime (step COERENZA STIME)

Causa misurata (analisi `proplus/analisi/annullamenti-smoke-42775993327.md`): lo Stratega decideva bene su numeri incoerenti del
motore (candidato, punto di decisione ed esecuzione usavano stime diverse). Ora **una sola stima** (`StimaUnica`), solo per le
operazioni dello Stratega (`OperazioneCongiunta.isStratega`): le operazioni scritte a mano (egitto/francia, [prova]/[prova2]/
[provallm]) e Hard non cambiano.
- **Forze**: unita' delle nazioni dell'operazione che possono essere sul bersaglio entro il round obiettivo: nel round stesso
  (`raggiungibiliOra`) terra per territori dell'alleanza, aerei con atterraggio, truppe sbarcabili (anche caricate su una costa
  amica e sbarcate nello stesso turno, `sbarcabili`); per un round successivo SOLO cio' che l'operazione trattiene (unita' ai
  luoghi di raccolta, carico dei trasporti nella zona di raduno, aerei di chi apre che arrivano in tempo alla raccolta, al
  massimo `aerei_apre`) PIU' le unita' raggiungibili entro k round (`raggiungibiliEntro`: terra k x movimento per territori
  alleati, aerei) e quelle sbarcabili ora; il motore le avvicina davvero (`avvicina`: le unita' di terra contate fanno un passo
  sicuro a turno verso la raccolta, trattenute) e le trattiene dall'acquisto (`trattenute`). Nota: la versione "solo cio' che e'
  gia' in raccolta" (commit 1f1c7e2) azzerava le conquiste (vedi risultati della run 42803941666). Escluse le unita' di altre
  operazioni attive dell'alleanza (`StimaUnica.riservate`: presidio tenuto, aerei/terra/trasporti ai raduni) e senza la guarnigione
  delle capitali (`guardiaCapitali`, stessa soglia delle operazioni). Conquista: tappa 1 (`calculateBattleResults`, solo aerei con
  ritirata), rinforzi nemici tra le tappe visti dal turno di chi apre, tappa 2; presa = P1 + (1 - P1) x P2; presidio = superstiti
  di terra (o l'unita' di terra piu' forte). Tenuta/rinforzo: difensori alleati + `rinforziPossibili` delle nazioni
  dell'operazione (terra entro 2 per territori alleati, niente antiaerea/difesa 0, non la guardia della capitale, al massimo
  `aerei_copertura` aerei che possono atterrare).
- **Contrattacco**: capitali e fabbriche con produzione >= `produzione_fabbrica_chiave` (3) = MASSIMO; altrove REALISTICO = la
  frazione `impegno` delle forze in portata + acquisti (le piu' vicine prima, per TUV), con `impegno` = frazione impegnata media
  di `StoricoNemico` pesata sulle osservazioni di tutte le operazioni dell'alleanza, almeno `impegno_nemico_minimo` 0,25; con
  meno di `osservazioni_minime_storico` 4 osservazioni almeno `impegno_nemico_prudente` 0,5 (`base_impegno` dice quale).
  Successo = presa x tenuta.
- **Dove**: candidati (`StrategaCandidati.valuta`, i primi `candidati_valutati` 14 dello screening rapido, che resta solo per
  ordinarli), stato strategico (`stima_motore_ora` di ogni operazione in corso, anche fuori lista), tappa 1 (`step1Stratega`:
  numeri, decisione del motore, LLM, unita' mosse = quelle contate; "contate ma non mosse" nel diario), punto `tenuta`
  (`tieni` del motore se la stima con i rinforzi > `soglia_ritirata`), soglie di rinforzo/ritirata (`holdPct`). La tappa 2
  resta quella di prima (attacco forzato di Hard) con la tenuta realistica. Prima stima a un punto di decisione salvata in
  `stima_decisione_prima` (misura di coerenza con `stima_avvio`).
- **Unita' contate = unita' trattenute**: Hard pianifica gli attacchi gia' nella fase d'acquisto (su una copia della partita), quindi
  trattenerle solo al combattimento era tardi (prova locale: 2 caccia russi del rinforzo di Egypt usati da Hard sui Paesi
  Baltici). All'acquisto di una nazione dello Stratega `OperazioniCongiunte.trattenuteAllAcquisto` (presidio tenuto e, sotto
  `soglia_rinforzi`, i rinforzi della stima; unita' in raccolta nel round di posizionamento; forze della tappa della nazione nel
  round obiettivo) va in `ProPlusTuning.holdCombatForPurchase`, che `combatHeldUnits` riconosce anche sulla copia (stessi id,
  stessa nazione e round). Anche nel combattimento di una tenuta i rinforzi sotto soglia restano fuori dagli attacchi di Hard.
  Costo: se poi la tappa viene rinviata, quelle unita' restano ferme quel turno.
- **Bersagli gia' in mano / presi da Hard**: niente candidato se una nazione dell'alleanza lo prende da sola nel round (stima rapida
  delle sue forze, win >= `soglia_presa_hard` 70%). Se il bersaglio di una conquista diventa dell'alleanza senza le tappe (a
  inizio turno di ogni nazione, prima della decisione strategica, alla tappa 1): TENUTA senza chiamare l'LLM se la tenuta stimata
  >= `soglia_tenuta_presa_hard` 30%, altrimenti chiusa dal motore (ANNULLATA, `chiusa_dal_motore`, causa C1). Flag
  `presa_senza_operazione`: non conta come eseguita.
- **Prima della decisione di inizio round** (`OperazioniCongiunte.primaDellaDecisione`): bersaglio tenuto perso ⇒ FALLITA
  (`fallita_prima_della_decisione`), conquista presa da Hard ⇒ come sopra; poi `chiudiFinite`.
- **Fattibilita' al lancio** (`OperazioniCongiunte.lancio`): scartati i candidati con raccolta oltre `orizzonte_round` (la
  `fattibilita` non limitata; dentro l'orizzonte il round minimo sale a quello della raccolta), zona di raduno non sicura (navi
  da guerra delle nazioni entro 2 zone + alleate nella zona contro l'attacco realistico), nessun luogo di raccolta aerea sicuro,
  tappa 1 oltre il tetto, tenuta < `tenuta_minima_candidato` 20% anche con i rinforzi; tutti in `candidati_scartati` con il
  motivo. **Sicurezza raduni**: `SOGLIA_SICUREZZA` 40 contro l'attacco massimo resta per le operazioni scritte a mano; per lo
  Stratega win% nemica dell'attacco realistico <= `soglia_sicurezza_raduno` 40 (`sicuro`).
- **Tetto di perdita** (`StrategaConfig.tettoPerdita`): `tetto_perdita_per_pu` 3 TUV per PU di valore, tra `tetto_perdita_minimo`
  20 e `tetto_perdita_max` 80; l'LLM puo' chiederne un altro fino a `tetto_perdita_max_llm` 120 (avvia e modifica). Riga
  "TETTO DI PERDITA - ..." nel diario quando ferma una tappa (`bloccoTetto`).
- **Riavvio**: niente riavvio dello stesso bersaglio entro `riavvio_round` 3 round da un'operazione annullata/fallita se il
  successo stimato dal motore non e' migliorato di `riavvio_miglioramento_punti` 5 (`Stratega.riavvioVietato`, rifiuto motivato).
- **Diario e misure**: `causa_annullamento`/`causa_testo` (`CauseAnnullamento`: C1 bersaglio dell'alleanza senza tappe, C5
  candidato fuori lista, C4 niente in raccolta dopo 2 round, giustificato = contrattacco massimo +30% dal lancio, C3/C2 successo
  del motore -15 punti dal lancio, altrimenti C6) per annulla dello stratega, degli ordini, del motore (rinvii) e chiusure del
  motore; flag `tappa_motore`, `tenuta_motore`; blocchi per alleanza in `Pro+ stratega llm blocchi: <alleanza>`
  (`tetto_perdita`, `sicurezza_raduni` = fasi con mosse verso il raduno negate, `quota_pu` = difesa limitata dalla quota delle
  operazioni, contata in `DiaryRecorder.purchaseDefenseShare`, `candidati_scartati`, `riavvii_rifiutati`) nel riepilogo.
- **Record perso (seme 503, R7)**: l'eccezione in `applica` dopo un annullamento saltava `chiudi`; causa non ricostruibile dai
  file. Ora `applica` e' in try/catch (riga "ERRORE nell'applicazione", `errore_applicazione` nel record), il diario del round
  e' scritto comunque (`StrategaDiario.scriviMinimo` se il diario completo fallisce).

### Step C1-bis: aerei trattenuti, ordine delle cause, valore d'alleanza in PU

Dalla [smoke] 42822465005: le offensive crollavano il round dopo il lancio (mediana 77 punti) perche' gli aerei contati per
una tappa futura non erano trattenuti (Hard li usava).
- **Ogni unita' contata e' trattenuta** (solo operazioni dello Stratega): per un round successivo `StimaUnica.forze` conta un
  aereo solo se e' su terra e puo' colpire il bersaglio DA DOVE E' (`raggiungibiliEntro`: distanza + atterraggio <= movimento,
  non piu' movimento x k; `OperazioniCongiunte.colpisceDaQui`), oppure se e' uno degli aerei di chi apre per la raccolta aerea
  (`aerei_apre`, volano li' con `gatherPlanes` che ora muove proprio quelli contati); aerei su portaerei o che dovrebbero prima
  avvicinarsi: non contati. Trattenuti: all'acquisto (`trattenute()` senza il filtro "solo terra" ⇒ `holdCombatForPurchase`),
  nel combattimento dei round di preparazione/posizionamento (`combat()`, anche se Hard ripianifica) e nel non combattimento
  (`avvicina`: aerei che colpiscono da li' fermi, unita' di terra contate tenute anche senza un passo sicuro). Diario/registro:
  `trattenute_acquisto[].aerei`, `aerei_trattenuti_ultimo_turno`, `aerei_turni_fermi` (turni-aereo fermi), riga "aerei
  trattenuti: ..." nelle riserve. Attacchi di Hard rinunciati per mancanza di quegli aerei: NON misurati (servirebbe un
  secondo piano d'attacco di Hard senza la trattenuta a ogni turno).
- **Ordine delle cause** (`CauseAnnullamento`): C1 → (con stima al lancio e stima ora) giustificato / C3 / C2 → C5 → C4 → C6.
- **Valore d'alleanza in PU equivalenti** (solo Stratega; formula e razionale in `stratega-llm.json` `valore_pu`): valore =
  `valore_bersaglio_PU` x presa x tenuta + TUV_nemico_distrutto − TUV_perso (1 TUV = 1 PU; TUV_perso = tappa 1 + tappa 2 se la
  1 non prende + (1 − tenuta) x presidio, come la v2). `valore_bersaglio_PU` = H x (2 x produzione + obiettivi nazionali in
  gioco (`ProNationalObjectiveUtils.stake`) + 5 PU x VC) + capitale (cassa del proprietario + suo reddito x H, regole di
  `ProUtils.capturedTreasury`/`capitalValue`), H = round di tenuta dell'operazione (2). `StimaUnica.Stima.valoreAlleanza`/
  `jsonValore` (in `stima_motore.valore_alleanza` per l'LLM e nel diario della tappa 1), `StrategaCandidati.valoreBersaglioPu`
  (`valore.componenti_PU` del candidato, `valore`/`valore_componenti` della definizione). La tappa 1 del motore lancia se il
  valore > 0. Il vecchio indice (produzione + valore_vc + valore_capitale) resta per ordinare i candidati, per
  `valore_minimo_tenuta` e per il tetto di perdita (`indice_valore` nella definizione). Prompt stratega v5: 1 riga sulla formula.
- Misure nuove in `ConfrontoSmoke`: mediana |stima al lancio − stima del round dopo| per offensive/sbarchi (`stima_round_dopo`,
  scritta da `Stratega` nello stato del round dopo il lancio), turni-aereo fermi. [smoke] semi 701-706.

### Step C1-ter: raggiungibilita' = movimento, bersaglio vuoto, TUV distrutti dei difensori presenti

- **Un solo controllo di sicurezza** (`OperazioniCongiunte.passiSicuri` / `arriviSicuri`, sopra `safeLand` → `sicuro`): lo usano
  le mosse (`stepToward`, `gatherPlanes`) e la stima (`haPercorsoSicuro`, movimento pieno, memo per stima). Per un round futuro
  `StimaUnica.forze` conta un'unita' di terra che deve camminare (non raggiungibile ora, non in raccolta ne' accanto al bersaglio)
  e un aereo per la raccolta aerea solo se una rotta supera quel controllo; le altre in `Stima.esclusePercorso`
  (`escluse_percorso_non_sicuro`, `_n` nella stima e nel diario della tappa 1). Restano contate le unita' raggiungibili ora (anche
  sbarcabili da un trasporto in questo turno). Luoghi di raccolta = `luoghiRaccolta` (stessi della stima e delle mosse).
- **Bersaglio vuoto**: presa 100% se nelle tappe c'e' un'unita' di terra capace di conquistare, 0% con soli aerei (`soloAerei`,
  `nota_presa` "serve un'unita' di terra"); `win_tappa1_pct`/`win_tappa2_pct` non scritti (nessun win% della tappa 1 nel confronto).
- **TUV distrutti** = solo i difensori presenti alla stima (`StimaUnica.destroyed`: difensori - quelli che restano dopo le tappe,
  per id); i rinforzi nemici attesi restano nel contrattacco/tenuta. Syria (run 42833255633): valore d'alleanza ~38 PU (49 TUV
  distrutti, 46 di rinforzi) → ~−8 PU.
- `ConfrontoSmoke`: unita' escluse per percorso non sicuro al lancio (per operazione), lanci con presa 0 per "solo aerei".

### Budget difensivo calcolato (step C2)

Solo per la voce "Pro+ Stratega LLM" (`Stratega.gioca`); Hard, Hard Beta, Pro+ (AI) e le operazioni scritte a mano invariati
(hook `ProTuning.defensePlan` vuoto di default). Valori in `stratega-llm.json` (`difesa`, `tetto_strategia_pct`), NON tarati.
- **Quando**: nell'acquisto di ogni nazione dello Stratega (`ProPlusAi.purchase`, dopo `trattenuteAllAcquisto`, sul tabellone
  reale prima della simulazione di Hard): `Tracciamento.aggiorna`, poi `Difesa.calcola`.
- **Minaccia (A)**: territori di terra della nazione + capitali/fabbriche dell'alleanza alleate alla nazione con sue unita'
  entro 2; prefiltro con UNA stima d'attacco nemica di Hard (`ProTerritoryManager.populateEnemyAttackOptions` su tutti i
  candidati: nemici che muovono prima del suo prossimo turno, insieme) e unita' di terra di **nemici reali**
  (`StimaUnica.nemiciReali` = `MinacciaReale.nemici`: in guerra o che possono dichiarare guerra ora; senza questo filtro al R1
  le unita' britanniche "minacciavano" Washington, come nello step 3c). Primi `max_territori` 8 (capitali e irrinunciabili
  prima, poi per valore). Per ognuno `op.minaccia(t)` + `StimaUnica.impegno`/`parte` (massimo su capitali e fabbriche chiave,
  realistico altrove, minimo prudente 0,5 con storico scarso) + `StimaUnica.tenuta`: la STESSA stima delle tenute (F);
  dallo step C2 anche `OperazioniCongiunte.minaccia` delle operazioni dello Stratega conta solo i nemici reali.
- **Valore (B)**: `valoreBersaglioPu` (H = `tenuta_round_default`) + TUV delle fabbriche + valore delle operazioni attive
  con il territorio tra i luoghi di raccolta. **Costo (C)**: unita' minime per `soglia_tenuta` 70% (ricerca binaria): prima
  `rinforziPossibili` (le stesse delle tenute, non riservate da altre operazioni, al massimo `max_unita_per_territorio` 12),
  poi acquisti del miglior difensore (2 x punti ferita + difesa per PU) solo nella fabbrica del territorio (le unita'
  piazzate altrove non si muovono prima del turno nemico); costo = PU degli acquisti + (1 - tenuta) x TUV delle unita'
  impegnate. Regola (`Difesa.decidi`): irrinunciabile (capitale, lista LLM) = difendi; sacrificabile (lista LLM, mai una
  capitale) = sacrifica; tiene gia' = difeso a costo 0; tenuta massima <= `soglia_ritirata` = sacrifica; altrimenti
  valore >= costo.
- **Budget (D, J)**: PU_strategia = min(PU - PU_difesa, `tetto_strategia_pct`% dei PU) (`Pro+ stratega llm tetto strategia:
  <alleanza>`, autoplay `--tetto-strategia`; default 70, al posto del vecchio `quota_pu_max_pct` 30); in `ProPurchaseAi` gli
  acquisti del piano sostituiscono `defend_land`, gli ordini (riserve delle operazioni) hanno al massimo PU_strategia (il resto
  accantonato con `reserve/release`), poi Hard spende tutto il resto. "Tetto limita" = taglio > 0 e riserve chieste >
  PU_strategia (PU tagliati = min(taglio, riserve - PU_strategia)).
- **Non combattimento (E, parziale)**: `ProPlusAi.playDefense` dopo le operazioni e prima di Hard: i rinforzi del piano vanno
  nei territori difesi; rinforzi e presidi dei difesi tenuti (`holdForOperation`) e fuori dagli attacchi di Hard
  (`holdCombatForPurchase`). **Non fatto**: Hard puo' ancora mandare unita' nei territori sacrificati (servirebbe un hook nelle
  destinazioni di `ProNonCombatMoveAi`, troppo invasivo).
- **Tracciamento (G)**: al lancio di una conquista `unita_contate` (`StimaUnica.contate`, id e luogo); a ogni turno di una
  nazione dello Stratega `tracciamento` [{round, turno, ferma, avvicinata, spostata_da_hard, altra_operazione,
  guardia_capitale, persa, dettagli}]; quando la stima strategica scende di >= 30 punti dal lancio `cali` [{presa/tenuta
  prima-ora, unita' contate prima-ora, unita' non piu' contate per motivo, difensori e contrattacco, causa, testo}] e una riga
  nel diario dello Stratega.
- **Diario e misure (H)**: in `stratega.txt` "=== R<n> <nazione> - piano difensivo: PU = difesa + strategia + Hard ..." con
  DIFESO/SACRIFICATO (valore, costo, tenuta prima -> dopo, massima, contrattacco, impegno, rinforzi, acquisti, motivo) ed
  "esito del turno prima"; "Difesa <nazione> R<n> (non combattimento): rinforzi mossi ..."; `stratega-riepilogo.json`
  `difesa` per alleanza (con `esito_tenuto` al turno dopo della stessa nazione). `ConfrontoSmoke`: sezione "Budget difensivo
  calcolato (step C2)" (PU per nazione, % strategia contro il 30% fisso, tetto, decisioni per fonte, capitali e irrinunciabili
  persi, calibrazione della stima di difesa, cause dei cali).
- **LLM**: stato `difesa_calcolata` (ultimo piano di ogni nazione), risposta `irrinunciabili`/`sacrificabili` (max 5),
  `Difesa.salvaListe`; prompt v5 aggiornato.

### Difesa di Hard e budget dinamico (step C2-bis)

Decisione di Matteo dopo la [smoke] del C2 (Asse 0,33 VC): il pianificatore difensivo C2 NON decide piu'. Solo per la voce
"Pro+ Stratega LLM"; Hard, Hard Beta, Pro+ (AI) invariati (hook vuoti di default).
- **Difesa = Hard**: acquisti difensivi di Hard (`purchaseDefenders` pieno, senza la quota `minimumShare` quando c'e' il
  tetto) e non combattimento di Hard. Nessuna guarnigione congelata: restano trattenute solo le unita' delle operazioni
  attive (`trattenuteAllAcquisto`, come prima del C2).
- **Budget** (`ProPurchaseAi.purchase`, `ProTuning.strategyCapPercent` = `Difesa.tetto`, default 70, `--tetto-strategia`):
  1) Hard compra la sua difesa (`defend_land`) ⇒ PU_difesa; 2) gli ordini (riserve delle operazioni) con al massimo
  min(PU rimasti, tetto% dei PU del turno) (il resto accantonato con `reserve/release`); 3) Hard spende il resto. Hook
  `ProDecisionRecorder.strategyBudget(ProStrategyBudget)` ⇒ `DiaryRecorder` ⇒ `Difesa.budgetAcquisto` (l'acquisto gira su
  una copia: i numeri sono scritti sul gioco reale da `ProPlusAi.purchase` con `Difesa.registraBudget`). "Tetto limita" =
  PU trattenuti > 0 e ordini con acquisti obbligati non fatti.
- **Liste dell'LLM** (contratto 1.5 invariato, `ProTuning.defenseLists` ⇒ `ProDefenseLists` per nome; capitale della
  nazione sempre irrinunciabile): sacrificabili ⇒ negli acquisti esclusi da `prioritizeTerritoriesToDefend` e segnati
  "non tenibili" (Hard non ci compra ne' ci piazza unita' di terra), nel non combattimento tolti da `prioritizeDefendOptions`
  con `canHold = false` (Hard non ci manda unita' a restare; passaggio e ritirata restano); irrinunciabili ⇒ negli acquisti
  tra i territori da difendere se il nemico vince > 100 − desiderata, e mai abbandonati dal controllo "vale la pena" (come
  la capitale, anche nel piazzamento); nel non combattimento mai tolti (salvo "tiene gia'") e provati per primi
  nell'ordine di Hard. Limite noto: se nemmeno provandoli per primi Hard riesce a tenerli tutti, il ciclo di Hard li toglie.
- **Ombra** (`Difesa.calcola`, all'acquisto, solo diario e `Pro+ stratega llm difesa: <alleanza>` con `ombra: true`): cosa
  avrebbe difeso/sacrificato il piano C2 e con quanti PU; limiti separati (12 rinforzi + 12 acquisti nella fabbrica del
  territorio); fabbriche vicine proprie (`Difesa.fabbricheVicine`: unita' che arrivano in una mossa su terra amica,
  difendono dal turno nemico DOPO: `acquisti_vicini`, `tenuta_turno_dopo_pct`). Fabbriche alleate non usabili: si piazza solo
  nei propri territori (`AbstractPlaceDelegate.canProduce`). Accanto: `reale` (PU difesa di Hard, budget, ordini, resto,
  tetto) e a fine turno (`Difesa.fineTurno`, da `ProPlusStrategaAi.place`) `difensori_inizio` → `difensori_fine_turno`,
  `hard_rinforzato`; esito al turno dopo (`esito_tenuto`). Righe in `stratega.txt`: "piano difensivo IN OMBRA", "Budget ...
  (reale)", "Difesa ... a fine turno (ombra contro Hard)". Prompt v5: la difesa la fa Hard con le liste; `difesa_calcolata` e'
  una stima.
- `ConfrontoSmoke`: sezione "Difesa di Hard e budget dinamico (step C2-bis)" (PU reali per nazione, % operazioni mediana e
  max, turni con difesa 0, tetto che trattiene/limita; ombra contro Hard con esito; fabbriche vicine; calibrazione della
  tenuta iniziale stimata).

### Interruttori di diagnosi dello Stratega (step R0)

Solo per la voce "Pro+ Stratega LLM", default = comportamento di prima (acceso). Proprieta' della partita `Pro+ stratega llm spento:
<alleanza>` = id spenti separati da virgola (`StrategaInterruttori`); opzione dell'autoplay `--stratega-spento Axis=liste+tenute`;
nessun pannello.
- `liste` spento: `ProPlusTuning.defenseLists` torna vuoto (Hard difende senza irrinunciabili/sacrificabili); l'LLM viene chiamato
  lo stesso e le liste restano nel diario.
- `tenute` spento: `StrategaCandidati.calcola` non aggiunge candidati tenuta/rinforzo; `StrategaFuoriLista.valida` rifiuta tenuta e
  rinforzo fuori lista ("tenute e rinforzi spenti"). I "rinforzi prioritari" (pesi dell'ammassamento) NON sono toccati.
- Test: `StrategaLlmCompletoTest.theSwitchesOfStepR0TurnOffTheListsAndTheHolds`, `AutoplayTest.parsesTheStrategistSwitchesOfStepR0`,
  `AutoplayTest.diagnosisOfStepR0ComparesTheStrategistConfigurations`.

### Correzioni dello Stratega (step R1, gruppo A)

Solo per la voce "Pro+ Stratega LLM" (operazioni `stratega-*`, `Stratega.gioca`); Hard, Pro+ (AI), operazioni scritte a mano
invariate. Valori nuovi in `stratega-llm.json` (`guadagno_minimo_tenuta_punti`, `nota_r1`), NON tarati.
- **A1 piano di Hard ricalcolato**: Hard pianifica il combattimento all'acquisto su una copia ed esegue il piano memorizzato
  (`AbstractProAi.move`), quindi il bersaglio forzato della tappa 2 (scritto nel combattimento) e le unita' trattenute dopo le
  operazioni non entravano nel piano. Hook minimo `AbstractProAi.forgetStoredCombatMove`/`hasStoredCombatMove` (protetti, mai
  chiamati da Hard); `ProPlusAi.playJointOperation` (solo Stratega): trattenute = quelle dell'acquisto ∪ quelle delle operazioni,
  e se c'e' un bersaglio forzato (`OperazioniCongiunte.forzaUnBersaglio`) o unita' trattenute non escluse all'acquisto il piano viene
  dimenticato e Hard ripianifica sul tabellone reale (blocco `piano_hard_ricalcolato`). Win% della tappa 2 dello Stratega con le
  stesse unita' dell'esecuzione (`attackers(..., false)`, senza gli sbarchi che Hard potrebbe aggiungere).
- **A2 insieme eseguibile**: `OperazioniCongiunte.eseguibili` = unita' che l'esecuzione muove nel turno (attaccanti diretti senza la
  guardia della capitale + carico dei trasporti nella zona di raduno), usato da `StimaUnica.forze` per il round corrente della nazione
  di turno (candidato, punto di decisione, presidio, tenuta); `step1Stratega` muove solo le contate (anche negli sbarchi). Contate e
  non mosse dopo `execute`: riga nel diario + `contate_non_mosse` nel registro e nei blocchi (riepilogo). Per i round futuri il
  conteggio resta quello del C1-ter.
- **A3 impegno per tipo di bersaglio** (`StimaUnica.TipoBersaglio`: conquista = offensiva, costa = sbarco, tenuta di territorio
  proprio = tenuta/rinforzo/difesa in ombra): lo storico del nemico e' mediato solo sulle operazioni dello stesso tipo; per una
  conquista o una costa (anche dopo la presa) mai sotto `impegno_nemico_prudente`.
- **A4 nemico**: in `StrategaCandidati` nemico = proprietario di un'altra alleanza non neutrale (non piu' "nemico della prima nazione");
  la guerra si verifica per OGNI nazione dell'operazione con `OperazioniCongiunte.guerraPossibile` (in guerra o puo' dichiararla per
  le regole della mappa, `StimaUnica.nemiciReali` in entrambe le direzioni) per la preparazione; unita' nemiche vicine e flotte nelle
  zone di sbarco = di nazioni di altre alleanze in guerra possibile con una nazione dello Stratega; acquisti nemici
  (`enemyPurchases`) = `nemicoDellOperazione`; esecuzione delle tappe solo con la guerra reale (`inGuerraPerLaTappa`, altrimenti
  rinvio "non e' ancora in guerra"); `presaDaHard` con la guerra reale; fuori lista con la guerra possibile.
- **A5 guardia della capitale fissata al lancio**: `OperazioniCongiunte.fissaGuardia` (da `Stratega.avvia`) salva in `Pro+ stratega
  guardia: <id>` le unita' che la minaccia del momento tiene in ogni capitale delle nazioni dell'operazione; `guardCapital` delle
  operazioni dello Stratega riusa quella guardia (a tabellone invariato le stime successive contano le stesse unita').
- **A6 paracadute = pausa**: nei punti di decisione il paracadute non e' piu' "decisione LLM: rinvia/ritira": la tappa resta in
  ESECUZIONE al round dopo senza rinvio contato (`pausa`, `pause_paracadute`, testo "PAUSA per paracadute"; oltre `round_max` la fine
  normale), la tenuta e' TIENI; nel record dell'ordine `azione = "paracadute"` (esclusa dalla calibrazione in `ConfrontoSmoke`).
- **A7 chiamata strategica ripetuta**: `KEY_ROUND` scritto solo dopo una risposta valida o dopo l'ultimo tentativo
  (`Pro+ stratega llm tentativi: <alleanza>` = "round:n", `MAX_TENTATIVI` 2); un errore o una risposta non valida viene riprovato una
  volta dalla nazione successiva dell'alleanza nello stesso round; "nessuna chiave", tetto $ e tetto chiamate non si riprovano.
  Portafoglio: `tentativi_falliti`, `round_decisi_al_secondo_tentativo`. Una riga nel log di gioco per OGNI fallimento (la chiave
  mancante una volta sola) e una nel diario dello Stratega.
- **A8 tenute**: candidato tenuta/rinforzo scartato se la tenuta che Hard ottiene da solo (`StimaUnica.tenutaDaSolo`: difensori presenti,
  senza rinforzi, stesso contrattacco realistico) e' gia' >= `soglia_rinforzi` o se il guadagno e' < `guadagno_minimo_tenuta_punti` 5;
  nel candidato `tenuta_hard_da_solo_pct`, `guadagno_tenuta_punti`, `valore_tenuta` = guadagno x valore. Costo ridotto:
  `trattenutaMinima` = il minimo di unita' (presidio prima, difensori piu' forti prima, poi rinforzi possibili; ricerca binaria) che
  porta la tenuta a `soglia_rinforzi`, nessuna se gia' tenuta, tutte se nemmeno tutte bastano; usata all'acquisto (`trattenute`) e nel
  combattimento della tenuta (evento `trattenuta_minima`, `presidio_liberato`). Il non combattimento continua a tenere tutto il
  presidio (le unita' non attaccano in quella fase).
- **Gruppo B fatto**: **B5** in `attackers` (solo Stratega) gli attaccanti diretti senza la guardia delle capitali e senza le unita'
  riservate da altre operazioni (tappa 1, tappa 2, insieme eseguibile); **B6** tetto di perdita della definizione proporzionale al
  valore in PU (`valore`, come il valore d'alleanza) e non all'indice; **B7** il presidio della stima di conquista comprende i
  rinforzi del non combattimento di chi chiude (`rinforziPossibili`, unita' non usate nelle tappe), come diceva gia' il commento;
  **B8** obiettivi nazionali in gioco di TUTTE le nazioni dell'alleanza nel valore del bersaglio. **D6** chiave di scarto = bersaglio
  + tipo + nazioni, candidati con successo stimato < 30% (`SUCCESSO_MINIMO_MENU`) fuori dal menu, menu ordinato per valore d'alleanza
  della stima unica. **Non fatto**: D5 (filtro "Hard lo prende da solo" con le soglie d'attacco vere di Hard e la stessa portata della
  stima): tempo.
- **Menu vuoto**: round con 0 candidati contati nel portafoglio (`round_menu_vuoto`, `round_menu_vuoto_elenco`) e riga nel diario.
- **Linea di base a regole** (`StrategaRegole`, `-Dproplus.stratega.regole=true`, autoplay `--stratega-regole si`): annulla le operazioni
  con successo stimato < 30%, continua le altre, avvia i candidati con valore d'alleanza positivo piu' alto fino al massimo; liste vuote;
  ai punti di decisione l'azione del motore. Nessuna rete, costo 0.

### Tenute spente e campagne in ombra (step R2a)

- **Tenute spente di default** (solo voce Stratega LLM): `StrategaInterruttori` ha un default per interruttore (`liste` acceso,
  `tenute` SPENTO, `ombra` acceso); proprieta' `Pro+ stratega llm spento: <alleanza>` e `Pro+ stratega llm acceso: <alleanza>`
  (autoplay `--stratega-spento`, `--stratega-acceso`). Niente candidati tenuta/rinforzo ne' fuori lista; la fase di tenuta DOPO una
  conquista non cambia. Prompt strategico v5: le istruzioni sulle tenute sostituite da una riga ("spenti, non proporli fuori lista").
- **Pianificatore di campagna IN OMBRA** (`ai/proplus/CampagnaOmbra`, chiamato in `ProPlusAi.purchase` dopo `Difesa.calcola` per le
  nazioni dello Stratega tranne la Francia, e a fine turno da `ProPlusStrategaAi.place`): solo diario, nessun effetto sul gioco
  (nessun acquisto, nessuna unita' trattenuta, nessuna chiamata LLM, nessun campo nel contratto, nessun dado: solo
  `ProBattleUtils.estimateStrength` e una stima d'attacco nemica di Hard per la regola 2.6). Valori in `stratega-llm.json`
  `campagna_ombra` (con la nota sulle approssimazioni), NON tarati.
  - 2.1 obiettivi: VC e capitali nemiche raggiungibili via terra (territori conquistabili: terra, non impassabili, di un'alleanza)
    entro `orizzonte_round` 6 tappe, al massimo 4 per nazione (le piu' vicine); le altre con una costa "non valutato: sbarco";
    etichetta con i piani della dottrina che le hanno come obiettivo o tappa.
  - 2.2 percorso a tappe (`GameMap.getRoute`), un round per tappa; guerra non ancora in corso: "possibile ora: la dichiara il tiro
    casuale di Hard (ProPoliticsAi:153-160)" (non cambiato), oppure il round della dichiarazione del piano, altrimenti "non possibile".
  - 2.3 arrivo = distanza / movimento (terra per territori conquistabili; aerei distanza / (movimento − 1)).
  - 2.4-2.5 punta come flusso per i margini 60/70/80: arrivi del round, battaglia con i difensori attesi (presenti + quota impegno
    A3 delle unita' di terra nemiche confinanti + fanterie comprabili nelle fabbriche nemiche entro 2), perdite attese, superstiti
    che reggono il contrattacco (terra entro 2, aerei entro movimento/2, stessa quota + acquisti); forza necessaria e scarto alla
    prima tappa che blocca; la campagna si ferma li'. Approssimazione dichiarata: forza nemica e perdite x `fattori_percentile`.
  - 2.6 retrovie e percorso (al massimo 10 territori propri per valore): a) nessuna unita' di terra nemica (sbarchi compresi) puo'
    arrivarci ⇒ 0; b) forza piccola (<= `forza_piccola_tuv`) ⇒ 0, oppure 1 fanteria se carri nemici possono fare blitz verso un
    territorio che conta; minaccia reale su un territorio che non conta ⇒ 0 (si accetta di perderlo); c) minaccia reale su un
    territorio che conta (VC/capitale, fabbrica propria, sul percorso, obiettivo nazionale) ⇒ presidio minimo di fanteria e
    artiglieria al margine 70, mai carri ne' aerei; "RILASCIATO" quando torna a)/b). Nel diario perdita attesa senza presidio e costo
    del presidio.
  - 2.7 acquisti per round (tipo e fabbrica per tempo d'arrivo, punto di ammassamento) e fattibilita' (scarto colmabile entro la
    scadenza con il 70% dei PU dopo la difesa di Hard dell'ultimo turno registrato).
  - 2.8 verifica a +1/+2/+3 round: difensori previsti contro reali (obiettivo e tappe), reddito e forza propria, perdita della prima
    tappa per margine contro la battaglia reale, regola 2.6 (attaccato/perso nel turno nemico dopo, unita' lasciate da Hard).
  - 2.9 uscite: `campagna-ombra-R<N>-<alleanza>.json` nel diario, blocco "Campagne IN OMBRA (nessun effetto sul gioco)" in
    `stratega.txt`, stato compatto `Pro+ stratega ombra: <alleanza>` (< 20 KB), `stratega_llm.<alleanza>.ombra` nel riepilogo,
    sezione "Campagne in ombra" del riepilogo generale.
- Test: `CampagnaOmbraTest` (ombra accesa = ombra spenta per le risposte del tuning e le proprieta' della partita; stato salvato e
  ricaricato; i tre casi della 2.6 e il rilascio), `NudoHardTest.axisStrategaWithoutKeyAnswersAsHardWithTheShadowOn` (turno intero),
  `AutoplayTest.shadowCampaignsOfStepR2aAreSummarized`.

### Misure in ombra R2a-bis (step R2a-bis, ancora nessun effetto sul gioco)

- `ai/proplus/CampagnaOmbraMisure` (nuova) + `CampagnaOmbra` (stesse chiamate di R2a). Valori in `stratega-llm.json`
  `campagna_ombra.r2a_bis`, ognuno `{"valore", "origine"}` (tutti "scelto", nessuno tarato; la quota iniziale di M2 non e'
  misurabile dalla run 42976494562 perche' non registrava i difensori presenti).
- **1.1 calcolatore vero**: `CampagnaOmbraMisure.calcolatore` legge (riflessione, nessuna modifica) l'`IBattleCalculator` dentro
  `ProOddsCalculator` (lo stesso di Hard). Perdite per simulazione: `ListBackedAggregateResults.getResults()` oppure la lista
  privata `runs` di `BoundedContextAggregateResults` (contatori dei superstiti per tipo, costo per NOME del tipo); se nessuna
  delle due e' leggibile, `ripetizioni_senza_lista` chiamate da 1 simulazione. Percentile = rango piu' vicino (monotono sulle
  stesse simulazioni). `simulazioni_calcolatore` 100. Cache per unita' identiche (i margini condividono la prima tappa).
- **Flusso v2** (`Calcolo.flussoV2`, campo `margini_v2` di ogni campagna, accanto a `margini` R2a che resta = M0 con i fattori):
  difensori del modello scelto (1.5), nessun fattore; ogni tappa stimata, tranne la PRIMA che la stima blocca e l'OBIETTIVO,
  combattute col calcolatore: presa = vittoria dell'attaccante, perdite = percentile del margine, tenuta = 100 − vittoria del
  contrattacco (`contrattacco`, invariato) sui superstiti. Forza necessaria/scarto = stima; se il calcolatore blocca dove la
  stima basta: "scarto non stimabile", non fattibile. Errore del calcolatore ⇒ la tappa resta stimata (`errore_calcolatore`).
- **1.2 tre modelli** in ogni previsione (`previsioni[].modelli`: tipo capitale/VC/fabbrica/altro, guerra gia' in corso,
  presenti, per round [M0, M2]); M1 = presenti. Verifica: righe `verifica.difensori_modelli` (una per territorio e round della
  previsione), stato `quote_m2` (per orizzonte: somma aumento reale, somma aumento previsto da M0 ⇒ quota di M2, limitata
  [0, 2]) e `errori_modelli` (ultimi 200 errori assoluti per modello). Modello del flusso v2 = mediana dell'errore assoluto piu'
  bassa con >= 10 verifiche per modello, prima `m2`.
- **1.3 contrattacco sulla punta**: a inizio turno (`inizioTurno`, stato `inizio.<nazione>`) i territori nemici e la posizione
  delle unita' di terra; a fine turno (`fineTurnoBis`, chiamato da `fineTurno`) i territori presi dalla nazione (da chiunque)
  ⇒ `punte` (forza nemica massima in portata = tutte le unita' di `contrattacco` senza quota ne' acquisti, tenuta stimata con
  `estimateStrength`); alla verifica successiva `verifica.contrattacco` (attaccato, forza impegnata = TUV perso dall'attaccante
  + `remainingAttackingUnits` del `BattleRecord`, tenuto).
- **1.4**: `previsioni[].perdite_calcolatore` (percentili della prima tappa del round valutata col calcolatore) contro la
  perdita reale ⇒ `verifica.battaglie_calcolatore` e `statistiche.battaglie_calcolatore_<m>`.
- **Misura 2** (`fineTurnoBis`): per ogni unita' di terra propria (infrastrutture escluse, antiaerea a parte) nei territori
  dei casi a/b del round: classe (`CampagnaOmbraMisure.classe`: antiaerea, appena piazzata, mossa nel turno, bloccata = nessun
  territorio amico entro il movimento piu' vicino al fronte, in transito = ferma da 1 turno e avvicinata nel turno prima,
  ferma davvero = ferma da >= 2 turni e spostabile, ferma da 1 turno), tipo, TUV, fabbrica, ferma da, distanza dal fronte
  (BFS sui territori di terra dal nemico piu' vicino, a fine turno). Stato `traccia.<nazione>` (id corto → [indice del
  territorio, round d'arrivo, avvicinata]; l'inizio partita conta come round 0), aggregato `misura2.<nazione>.<caso>.<classe>`
  = [unita'-turno, TUV] + `turni` + `tipi_ferme`; righe in `retrovie-ombra-R<N>-<alleanza>.json`. Caso b: `persi` (territorio,
  valore, chi l'ha preso, unita' di Hard a fine turno prima della caduta, `ripreso` "R<n>" se dell'alleanza a fine turno della
  nazione nel round della scoperta o in quello dopo, altrimenti "no").
- Autoplay: `OmbraDettagli` legge i file `campagna-ombra-*` e `retrovie-ombra-*` del diario ⇒ `riepilogo.json`
  `ombra_dettagli.<alleanza>` (righe compatte complete); `ConfrontoOmbra.writeBis` scrive la sottosezione "R2a-bis" della
  sezione "Campagne in ombra" (1.2 per orizzonte e per tipo/guerra, quota M2 osservata, 1.3 calibrazione a fasce del 20% e
  quota impegnata per tipo, 1.4, 1.5 fattibili v2 contro M0 per round, Misura 2 per nazione e caso, caso b persi/ripresi).
- Test: `CampagnaOmbraTest` +4 (percentili ordinati sulle stesse forze e cache; i tre modelli, la quota osservata e la scelta
  del modello; le classi della Misura 2 su una posizione costruita; un territorio preso diventa una punta) + controllo del
  calcolatore nell'ombra accesa = spenta; `AutoplayTest.shadowMeasuresOfStepR2aBisAreSummarized`.

### Impegno (step R2b)

Prima campagna che AGISCE, solo per la voce "Pro+ Stratega LLM" e solo con l'interruttore `impegno` acceso (default nel file dati
`stratega-llm.json` `impegno.acceso_di_default` = **false**: spento = comportamento di prima; si accende con la proprieta' `Pro+
stratega llm acceso: <alleanza>` = `impegno` (autoplay `--stratega-acceso Axis=impegno`) o con la casella "Impegno" del pannello
Stratega, salvata nel profilo utente e copiata nella partita da `Stratega.registra`). Una nazione (tutte quelle dello Stratega tranne
la Francia), via terra, un obiettivo alla volta; niente tandem, niente sbarchi, tenute spente, nessuna chiamata LLM. Valori in
`stratega-llm.json` `impegno`, ognuno `{"valore", "origine": "scelto"}`: quota PU 70, soglia d'attacco 70, durata minima 3 round,
margine di scelta 80, distanza "vicina" 2, tipi vicino infantry/artillery, lontano mech_infantry/armour. NON tarati.
- **1 Obiettivo** (`Impegno.inizioTurno`, acquisto della nazione, tabellone reale): candidati = `CampagnaOmbra.Calcolo.obiettivi` (VC
  o capitali nemiche raggiungibili via terra entro 6 tappe, le 4 piu' vicine) con il proprietario GIA' in guerra con la nazione;
  per ognuno il flusso v2 col modello M1 (`valutaImpegno`, difensori = presenti) al margine 80. Regola (`Impegno.scegli`): i
  fattibili, quello con meno tappe; se nessuno, lo scarto piu' piccolo (scarto "non stimabile" dopo quelli stimati); parita': indice
  di valore piu' alto, poi nome. Nessun obiettivo nuovo con la capitale propria in caso c.
- **2 Inerzia** (`Impegno.motivoFine`, nessuna stima tra gli ingressi): chiude solo "preso" (della nazione), "non piu' del nemico"
  (proprietario non piu' in guerra / di un'altra alleanza), "rotta assente" e "capitale in caso c" — le ultime due solo dopo 3 round;
  prima: rotta assente = operazione SOSPESA nel turno (niente acquisti/instradamento/forzature), capitale in caso c = si continua con
  il presidio della capitale tolto dai PU. Preso ⇒ al turno dopo si sceglie il successivo.
- **3 Acquisti**: PU_op = floor(70% x (PU del turno − costo del presidio minimo 2.6 caso c MANCANTE in capitale e fabbriche proprie;
  le unita' di terra proprie gia' li' contano prima)) (`puOperazione`). Fabbrica = propria piu' vicina via terra alla prossima tappa;
  distanza <= 2 ⇒ fanteria/artiglieria, altrimenti fanteria meccanizzata/carri, alternati finche' entrano nei PU (`composizione`).
  Ordini obbligati (`ProPurchaseOrders`, proprieta' `Pro+ stratega impegno ordine: <nazione>`) con `minimumShare` = 100 x PU_op /
  PU: `strategyCapPercent` torna vuoto in quel turno ⇒ percorso `purchaseDefendersWithinPlanShare` di ProPurchaseAi (capitale e
  fabbriche a rischio difese senza limite, il resto della difesa entro il 30%), poi gli ordini, poi Hard col resto. Al piazzamento
  (`dopoIlPiazzamento`) le unita' nuove dei tipi ordinati (prima le piu' vicine alla fabbrica) sono seguite per id.
- **4 Instradamento** (`nonCombattimento`, SOLO non combattimento, prima di quello di Hard): unita' di terra seguite + quelle che a
  inizio turno erano in territori di caso a/b (regola 2.6 su tutti i territori propri con unita' di terra), che hanno ancora
  movimento (Hard non le ha usate in battaglia) ⇒ un passo verso il raduno (territorio amico prima della prossima tappa sulla rotta;
  tappa e raduno fissati all'acquisto, ricalcolati solo se la tappa e' stata presa nel combattimento), SOLO su terra amica, verso il
  territorio amico piu' vicino al raduno dove il contrattacco realistico (`CampagnaOmbra.Calcolo.contrattacco`, quota d'impegno A3 +
  acquisti) col calcolatore di Hard vince <= `soglia_sicurezza_raduno` (40, la stessa dei raduni delle operazioni). Unita' mosse e
  gia' al raduno restano ferme nel non combattimento di Hard (`holdForOperation`). Nel combattimento NIENTE e' trattenuto.
- **5 Attacchi forzati** (all'acquisto, prima che Hard pianifichi): prossima tappa e obiettivo (proprietario in guerra), attaccanti
  = TUTTE le unita' in portata secondo le opzioni d'attacco di Hard (`populateAttackOptions`: max + anfibie), difensori reali;
  vittoria e P80 delle perdite dal calcolatore (`CampagnaOmbraMisure.simula`, 100 simulazioni). >= 70% (`forza`) ⇒ proprieta' `Pro+
  stratega impegno forzati: <nazione>` = "round|T1;T2" ⇒ `OperazioniCongiunte.forzaBersaglio` vero (stesso meccanismo delle
  offensive: priorita' +1000, tenuto anche se "non conviene"), soglia minima di Hard = 30% (`Direttive.SOGLIA_MINIMA_ASSOLUTA`).
  Sotto soglia decide Hard. Esito nel non combattimento: vinto / non preso / non attaccato, perdite reali (registri di battaglia)
  contro il P80. Limite visto in prova: la forzatura NON scavalca la "postura difensiva" di Hard (capitale minacciata, motivo
  `defensive_stance`) e Hard puo' attaccare con meno unita' di quelle contate (basta il 30%).
- **6 Copertura**: sulle tappe prese (registro `tappe_prese`) ancora proprie e in caso c, restano ferme fino al presidio minimo 2.6
  di fanterie/artiglierie presenti; niente altro.
- **7 Opportunismo**: nessuna unita' trattenuta o riservata nel combattimento (test). Approssimazione: la priorita' +1000 di un
  bersaglio forzato puo' togliere unita' ad altri attacchi di Hard nello stesso turno (non misurato in controfattuale).
- **Diario**: blocco "=== R<n> <nazione> - Impegno (step R2b, AGISCE) ===" in `stratega.txt` (candidati, scelta/cambio col motivo,
  rotta, tappa, raduno, attacchi con vittoria/P80/FORZATO, acquisti, esiti, copertura, instradate, comprate) + record `impegno` in
  `stratega.jsonl`. Stato per alleanza `Pro+ stratega impegno: <alleanza>`: `nazioni` (obiettivo, dal_round, tappa, raduno, unita'
  seguite per id, max 200), `storia` (obiettivi chiusi: durata, motivo, round di presa), `turni` (PU turno/caso c/op/spesi, ordine,
  fabbrica, attacchi, instradate, perse in viaggio), `perse_viaggio` (unita' seguite vive a fine turno e sparite al turno dopo).
  `stratega_llm.<alleanza>.impegno` nel riepilogo (senza id).
- Test: `ImpegnoTest` (8: obiettivo NON annullato quando la stima scende; 70% dei PU dopo il presidio della capitale; l'unita' non
  usata in battaglia si avvicina al raduno; nel combattimento Hard ha le stesse unita' con interruttore acceso e spento; forzato a 70
  e non a 69; spento = Hard; regola di scelta; valori del file), `AutoplayTest.theCommitmentOfStepR2bIsSummarized`.

### Preparazione e programmi (step R2c)

Corregge R2b e aggiunge i programmi permanenti, tutto dietro lo stesso interruttore `impegno` (spento di default = comportamento di
prima; solo voce "Pro+ Stratega LLM"). Nessuno sbarco coordinato tra nazioni, nessun conto d'alleanza, tenute spente, livello LLM
invariato; l'assalto anfibio lo decide Hard. Valori in `stratega-llm.json` `impegno.r2c` (tutti "scelto", nessuno tarato), letti da
`Programmi.Config`. Classe nuova `ai/proplus/Programmi` (config, carico bilanciato, spola USA, Medio Oriente); hook nuovi in `ProTuning`
(default vuoti, Hard non li usa): `purchaseOrdersBought` (chiamato in `ProPurchaseAi` dopo `ProPlanPurchase.buy`) e `reviewAttacks`
(chiamato in `ProCombatMoveAi.doCombatMove` subito prima di `doMove`), implementati in `ProPlusTuning` → `Impegno.acquistato`/`rivedi`.
- **A due fasi** (`Impegno.fase`, stato `fase` della nazione, `turni[].fase`): a ogni acquisto il calcolatore con TUTTE le unita' in
  portata e i difensori reali sulla prossima tappa: >= `soglia_esecuzione` 70 ⇒ ESECUZIONE (raduno nel territorio prima della tappa,
  attacchi forzati su tappa/obiettivo >= 70), altrimenti PREPARAZIONE: acquisti per l'operazione, nessun attacco forzato, nel non
  combattimento le SOLE unita' comprate vanno verso la **base sicura** (`baseSicura`: la via di terra amica dalla fabbrica d'acquisto
  alla partenza + la rotta prima della tappa; il territorio proprio piu' vicino alla tappa dove il contrattacco realistico
  `CampagnaOmbra.Calcolo.contrattacco` vince <= `soglia_base_sicura` 40; nessuna ⇒ restano dove piazzate). Un obiettivo non fattibile
  resta (inerzia R2b) ma in PREPARAZIONE.
- **B1**: si instradano solo le unita' comprate (seguite per id); le unita' dei territori di caso a/b non sono piu' toccate (tolto
  `retrovie`).
- **B2** (`Impegno.rivedi`, `completa`): dopo che Hard ha scelto attacchi e unita', ogni bersaglio forzato e' ricalcolato con le unita'
  che Hard manda davvero (+ sbarchi e bombardamenti): >= 70 "eseguito"; sotto, unita' di terra proprie in portata (`getMaxUnits`) non
  impegnate in altre battaglie aggiunte una alla volta (attacco piu' alto prima) fino a 70 "completato"; altrimenti "rinunciato" (unita',
  sbarchi, bombardamenti tolti: nessuna mossa). Aerei mai aggiunti (atterraggio non verificato). Registro in memoria per
  "nazione|round" (ultima chiamata = piano eseguito: con il piano memorizzato di Hard la revisione avviene nella simulazione
  dell'acquisto e passa al piano reale), scritto nel diario e in `turni[].revisioni` / `attacchi[].revisione` al non combattimento.
- **B3 "0 PU di 23 previsti"** (diagnosi su seme 1102, Alleati): due cause. (1) `purchaseDefendersWithinPlanShare` di Hard difende
  SENZA limite capitale e fabbriche con win% nemica oltre la sua soglia di guardia (non la regola 2.6): es. Russia R4 "difesa 33 PU,
  al piano 6 PU" con presidio 2.6 stimato 7 PU ⇒ gli ordini restano senza PU. Non cambiato (e' la difesa di Hard, coerente con C2-bis):
  ora registrato (`turni[].pu_dopo_difesa_hard`, `obbligati_mancanti`, riga "Ordini non eseguiti" nel diario). (2) Le unita'
  "dell'operazione" erano riconosciute per TIPO tra tutte le nuove unita' (anche quelle comprate da Hard, o perse se Hard piazzava
  altrove) ⇒ conti sbagliati in piu' e in meno. Corretto: `Impegno.acquistato` salva il `ProPurchaseOrders.Result` (unita' per
  categoria e piazzamenti) e `dopoIlPiazzamento` segue esattamente le unita' delle categorie "impegno <tipo>" nei territori di
  piazzamento del risultato. `quota_minima` degli ordini = PU davvero ordinati (campagna + programma) / PU.
- **B4**: campagne via terra solo per `nazioni_campagna_terra` (Germans, Italians, Russians, British); USA mai (obiettivo chiuso
  "nazione senza campagne via terra"); Regno Unito solo verso `territori_uk_campagna` (Africa/Medio Oriente: tra VC e capitali in
  pratica l'Egitto); Russia (`nazioni_solo_fattibili`) sceglie solo un obiettivo fattibile a margine 80 (`scegliFattibile`) e, se
  quello tenuto non e' piu' fattibile, nel turno e' SOSPESA "gioca come Hard" (niente ordini, forzature, instradamenti).
- **C programma USA** (dal R1, `Programmi.Turno.acquisti` + `spola`): PU = 70% di (PU − presidio della capitale in caso c); regola del
  **carico bilanciato** (`Programmi.caricoBilanciato`, testo in `impegno.r2c.carico_bilanciato`): scorta di cacciatorpediniere solo
  finche' la zona peggiore della spola (zone del porto, rotta piu' corta fino alle zone del Regno Unito, zone della base) ha contrattacco
  realistico (unita' in portata dalle opzioni nemiche di Hard, quota A3 di `StimaUnica.impegno`, piu' care prima) > 40, max 2 per turno;
  truppe (`tipi_spola` alternati) solo finche' truppe in attesa al porto + comprate entrano nei posti liberi dei trasporti entro 2 zone
  dal porto (+ trasporti comprati ora); un trasporto MAI se ne esiste uno fermo e vuoto entro 2 zone dal porto, altrimenti quando le
  truppe non entrano piu'. Spola nel non combattimento (prima di Hard): 1) trasporti vuoti nelle zone della spola o entro 2 dal porto
  tornano verso il porto; 2) carico al porto (unita' con attacco > 0, le piu' grandi prima, presidio della capitale escluso); 3) trasporti
  carichi verso la zona del Regno Unito piu' vicina, fermandosi nella zona piu' lontana raggiungibile con contrattacco realistico <= 40
  (con navi da guerra della stessa zona come scorta, max 4), e scarico nel Regno Unito se arrivati. Unita' mosse/tenute ⇒
  `holdForOperation` (solo non combattimento). **Regole della mappa verificate (XML)**: prima della guerra gli USA sono "Neutrality" con
  i britannici (non possono scaricare nel Regno Unito), hanno `movementRestrictionTerritories` (zone 65, 66, 85, 86, 88, 90, 103, 106,
  107, 116, 117, 120, 122 vietate) tolte dal trigger "Americans_Unrestricted_Movement" quando sono in guerra con un paese dell'Asse; la
  guerra arriva al piu' tardi dopo il piazzamento USA del R3 (`triggerAttachment_Americans_War_Japanese`, alleati con i britannici) o
  prima se attaccati ⇒ prima della guerra i trasporti caricano e restano carichi sulla costa est (tenuti nel non combattimento).
- **D programma Regno Unito**: 1) Londra presidio 2.6 caso c e 2) Egitto (`presidi_prioritari`) tolti dai PU (`puCasoC`); Egitto perso
  ⇒ obiettivo via terra come in R2b; 3) forza da sbarco in patria = 70% di (PU − presidi − PU della campagna) col carico bilanciato
  (porto United Kingdom); 4) Medio Oriente (`medio_oriente`): Persia e Northwest Persia (Neutral_Allies, Friendly_Neutral con
  canTakeOverOwnedTerritory) prese entrando nel non combattimento con la unita' piu' economica gia' confinante (non da capitale/Egitto);
  Iraq (Neutral_Axis, Unfriendly_Neutral = guerra, 3 fanterie, 2 PU, nessun trigger politico) attacco forzato solo con le unita' gia' in
  portata e vittoria >= 70, nessun acquisto; Arabia Saudita, Turchia, Afghanistan (Neutral_True, Strict_Neutral) esclusi: servirebbe la
  guerra ai neutrali veri, che rende gli altri neutrali veri amici dell'Asse.
- Ordini: un solo ordine per nazione e round (`Pro+ stratega impegno ordine: <nazione>`) con `tipi` (campagna, categorie "impegno
  <tipo>") e `tipi_programma` (categorie "programma <tipo>"), fabbriche preferite = fabbrica della campagna + porto del programma.
- Riepilogo: `Monitor` conta `portate_regno_unito` per nazione e round (unita' scaricate da trasporti nel Regno Unito); `ConfrontoImpegno`
  scrive la sottosezione "Step R2c: preparazione e programmi" (reddito e TUV per alleanza a R4/R8/R12, Russia, fasi e attacchi forzati
  per nazione, USA e Regno Unito per round: trasporti / fermi vuoti / portate nel Regno Unito / sbarcate in Europa occidentale, primo
  sbarco USA, prima testa di ponte tenuta 2 round = `prima_testa_di_ponte` del riepilogo).
- Test: `ImpegnoTest` +7 (valori del file; esecuzione a 70 e non a 69; in preparazione nessuna unita' preesistente mossa e nessun
  attacco forzato; attacco forzato rinunciato con le unita' di Hard insufficienti e intatto a interruttore spento; Russia senza obiettivo
  fattibile = Hard; carico bilanciato; trasporto USA carico verso il Regno Unito e vuoto di ritorno, posizione costruita su Global 1940),
  tolto il test R2b dell'instradamento delle retrovie; `AutoplayTest.theCommitmentOfStepR2bIsSummarized` esteso.

### Sbarco coordinato e teatri (step R3a)

Dietro lo stesso interruttore `impegno` (spento di default = comportamento di prima), solo per le nazioni di `impegno.r3a.nazioni_r3a`
(Americans, British, Russians: gli Alleati dello Stratega). **L'Asse resta R2c** (nessuna riga di codice dell'Asse cambia; tandem
Italia-Germania, livello LLM e tenute non toccati). Valori in `stratega-llm.json` `impegno.r3a`, ognuno `{"valore", "origine"}` ("scelto",
"richiesta dello step R3a" o "dalla mappa"), letti da `SbarcoCoordinato.Config`; nessuno tarato. Classi nuove `ai/proplus/SbarcoCoordinato`
(teatro, preparazione, via libera, sbarco, Regno Unito, testa di ponte, tetto) e `ai/proplus/RegistroDecisioni` (registro); hook nuovi in
`ProTuning` (default = Hard): `buysSeaTransports` (chiamato in `ProPurchaseAi.purchase`: `false` ⇒ `ProPurchaseOptionMap.withoutSeaTransports()`,
copia senza trasporti) e `amphibiousHeldUnits` (in `ProCombatMoveAi`, aggiunte alle unita' gia' usate quando Hard sceglie chi caricare per
un assalto anfibio); `ProPlusAi`: trattenute R3a unite a quelle dell'acquisto (`holdCombatForPurchase`) e `playCoordinatedLanding` nel
combattimento prima di Hard (poi `holdCombat` delle unita' mosse e `forgetStoredCombatMove`).
- **1 Teatro** (`Turno.teatro`, acquisto USA = inizio round per l'alleanza; il Regno Unito usa il teatro corrente): NORD (base United Kingdom)
  e SUD (base Morocco se dell'alleanza, altrimenti Gibraltar). Bersagli dalla mappa (zone entro 2 dalle zone della base, territori costieri
  di proprieta' iniziale tedesca/italiana/francese, vedi `teatri`), a ogni turno solo quelli di un nemico. Aperto = base dell'alleanza E
  zona peggiore della spola verso la base (`Programmi.Turno.zoneSpolaVerso`: zone del porto USA, rotta piu' corta, zone della base) con
  contrattacco realistico (`Programmi.Turno.vittoriaNemicaMare`, navi alleate della zona + la scorta USA nelle zone del porto) <= 40.
  Uno aperto = quello; entrambi = punteggio (tenuta d'alleanza stimata del bersaglio migliore x valore; forze = unita' di terra USA e UK
  alla base + carico USA entro 2 zone dalla base; tenuta = 100 − vittoria del contrattacco realistico `CampagnaOmbra.Calcolo.contrattacco`
  contro i superstiti medi della battaglia; valore = produzione + 10 VC + 10 capitale + PU degli obiettivi nazionali tolti, dalla mappa);
  nessuno = resta. Inerzia `sceltaTeatro`: cambio solo dopo 3 round dall'ultimo e mai con un trasporto USA carico fuori dalle zone del
  porto (ondata in mare). La base segue il teatro; `Programmi.Turno.base()` legge la base di R3a (`SbarcoCoordinato.baseCorrente`).
- **2 Sbarco coordinato**. PREPARAZIONE (`preparazione`): le unita' di terra della nazione alla base sono trattenute dal combattimento di
  Hard (anche dal carico anfibio) e tenute ferme nel non combattimento (difendono la base); non se la base confina con terra nemica (testa
  di ponte, Marocco accanto a un'Algeria dell'Asse: li' le usa la campagna via terra). VIA LIBERA (`viaLiberaUsa`, acquisto USA, forze
  reali): per ogni bersaglio del teatro il carico in posizione (`piano`: trasporti USA carichi che raggiungono una zona di sbarco libera
  da nemici entro il movimento, rotta senza nemici + trasporti vuoti nelle zone della base caricati con le unita' USA alla base, le piu'
  forti prima, meno il presidio caso c se la base e' il porto); vittoria e superstiti medi dal calcolatore di Hard, P80 dal calcolatore
  vero (100 simulazioni); rinforzi britannici (`rinforziUk`: trasporti britannici nelle zone della base che arrivano alla zona del
  bersaglio, riempiti con le unita' britanniche alla base meno il presidio di Londra dell'ultimo turno UK); via libera = vittoria >= 70 E
  contrattacco realistico <= 40 contro superstiti USA + rinforzi (`viaLibera`); tra i bersagli col via libera quello di valore piu' alto.
  SBARCO (`combattimento`, combattimento USA prima di Hard): carico, rotta, scarico di TUTTO il carico in un colpo; le unita' mosse escono
  dal piano di Hard. REGNO UNITO (`azioneUk`, acquisto UK): ondata USA eseguita e bersaglio preso ⇒ RINFORZO nel non combattimento (truppe
  alla base sui trasporti britannici verso la testa di ponte); ondata eseguita e bersaglio non preso ⇒ COMPLETAMENTO nel combattimento solo
  con vittoria >= 70; nessuna ondata ⇒ sbarco da solo solo con vittoria >= 70 e tenuta da solo (contrattacco <= 40 contro i soli superstiti
  britannici). DOPO (`aggiornaBase`, acquisto USA): la testa di ponte piu' recente del teatro, dell'alleanza e con le zone della spola sicure
  (<= 40) diventa la base; base persa ⇒ base del teatro.
- **Campagne** (`Impegno.scegliObiettivo` con `SbarcoCoordinato.bersagliCampagna`, stesso meccanismo a fasi di R2c): Regno Unito prima
  l'Egitto (R2c), poi i territori dell'Asse in Nord Africa (`nord_africa`, anche non VC) e, con una testa di ponte tenuta, France, Germany,
  Southern Italy; USA: con una testa di ponte tenuta France, Germany, Southern Italy; Nord Africa solo col teatro SUD e base Morocco o
  Gibraltar. Acquisti per il Nord Africa solo da una fabbrica propria entro `distanza_fabbrica_africa` 3 via terra (il Regno Unito non ne ha:
  verificato sulla mappa, fabbriche britanniche United Kingdom, Quebec, Union of South Africa); le campagne dalla testa di ponte non hanno
  fabbriche collegate via terra (nessun acquisto, solo attacchi forzati >= 70 con le unita' in portata).
- **4 Tetto ai trasporti** (`tetto`): con un trasporto fermo e vuoto entro 2 zone dalle zone del porto (`Programmi.Turno.fermiVuoti`, la
  definizione del carico bilanciato) la proprieta' `Pro+ stratega r3a tetto: <nazione>` = round ⇒ `buysSeaTransports` falso ⇒ nessun
  trasporto nelle opzioni d'acquisto del turno (anche per gli ordini del programma, che non ne comprerebbero comunque).
- **5 Russia**: non e' in `nazioni_campagna_terra` di R3a ⇒ nessun obiettivo, nessun ordine, nessuna forzatura: gioca come Hard.
- **Registro** (`RegistroDecisioni`, file `impegno-decisioni.jsonl` nella cartella della partita del diario + memoria per i test): righe
  `decisione` (id `R<round>-<nazione>-<tipo>-<n>`, round, nazione, tipo in `TIPI`, `alternative` con i numeri, `scelta`, `motivo`
  {codice in `MOTIVI`, frase}, `parametri`) e righe `esito` con lo stesso id: sbarco (preso, perdite reali e P80, vittoria e tenuta stimate),
  tenuta dopo 1 e 2 round (controllata all'acquisto USA dei round dopo), unita' perse in mare (trasporti dell'ondata; trasporti e carico della
  spola a fine turno), rinforzi arrivati, comprate da Hard col tetto, obiettivo della campagna preso (entro 6 round). Tipi: teatro,
  bersaglio_sbarco, via_libera_o_attesa (con `parametri.manca`), sbarco, rinforzo_testa_di_ponte, cambio_base, acquisto_programma,
  tetto_trasporti, spola, campagna_africa, campagna_testa_di_ponte (aggiunto), unita_trattenute.
- Stato per alleanza `Pro+ stratega r3a: <alleanza>` (teatro, teatro_dal, base, base_origine, round_teatro, cambi, ondata, azione_uk,
  teste_di_ponte, pendenti, trattenute, tetto_aperto, seq); `stratega_llm.<alleanza>.impegno.r3a` nel riepilogo (teatro, base, round per
  teatro, cambi, teste di ponte).
- Autoplay: `Monitor` per round `nazioni.<Americans|British>.regioni` (unita' di terra per regione: base della spola di R3a o United Kingdom,
  patria, mare, europa_occidentale, mediterraneo_nord_africa, altrove; liste in `impegno.r3a.regioni`), `nord_africa_asse`, `teatro_r3a`;
  `RegistroLettura` ⇒ `riepilogo.json` `impegno_decisioni` (righe complete del registro); `ConfrontoR3a` scrive la sottosezione "R3a: sbarco
  coordinato e teatri" della sezione "Impegno". Modalita' `[impegno]`: semi 1121-1140.
- Test: `SbarcoCoordinatoTest` (11: valori del file; interruttore spento = niente; teatro unico aperto scelto e base che segue il teatro;
  nessun cambio prima di 3 round ne' con ondata in mare (regola + tabellone); via libera a 70 e non a 69; via libera negata senza tenuta
  d'alleanza e concessa coi rinforzi britannici (tabellone costruito su Normandy); sbarco con tutto il carico in un colpo; Hard non usa la
  forza trattenuta (opzioni d'attacco e carico anfibio) e la tiene ferma nel non combattimento; tetto ai trasporti ed esito; Russia = Hard;
  ogni decisione ha la riga nel registro e l'esito quando verificabile), `AutoplayTest.theCoordinatedLandingOfStepR3aIsSummarized`.

### Scelte di R3a (fatte da solo, con il perche' e l'alternativa scartata)

1. **Bersagli dei teatri** dalla mappa (script sulle connessioni dell'XML): zone entro 2 (un movimento di trasporto) dalle zone della base,
   territori costieri di proprieta' iniziale dell'Asse o francese (la Francia cade al R1). Esclusi French Guiana e French West Africa (fuori
   teatro); Holland Belgium e Normandy solo NORD, Morocco solo SUD. Scartato: calcolarli a ogni turno (cambierebbero col tabellone).
2. **Base SUD**: Morocco se dell'alleanza, altrimenti Gibraltar (Morocco confina con l'Algeria: serve alla campagna USA verso est).
   Scartato: Gibraltar prima (isolata via terra).
3. **Teatro aperto** richiede anche una base dell'alleanza; i difensori della zona sono le navi alleate li' + la scorta USA delle zone del
   porto (come la scorta del carico bilanciato). Scartato: zona senza difensori (sempre chiusa con un solo aereo nemico in portata).
4. **Punteggio**: tenuta = contrattacco realistico contro i superstiti MEDI della battaglia di tutte le forze alla base o in arrivo; valore
   = indice di R2b (produzione + 10 VC + 10 capitale) + PU degli obiettivi nazionali italiani tolti (Nord Africa 5, Southern France 5).
   Scartato: pesare anche la vittoria (il prompt dice tenuta x valore).
5. **Scelta del teatro solo nel turno USA**; prima del primo turno USA il Regno Unito usa `teatro_iniziale` NORD.
6. **Forza trattenuta** = TUTTE le unita' di terra della nazione alla base (non solo quelle del programma: R2c non segue per id gli acquisti
   del programma); NON trattenute se la base confina con terra nemica (lo sbarco da li' e' via terra: le usa la campagna). Scartato: seguire
   per id le unita' della spola (le unita' britanniche in patria non sono distinguibili).
7. **Carico anfibio di Hard**: verificato nel codice che `ProCombatMoveAi` sceglie le truppe da caricare da `getUnitsToTransportFromTerritories`
   ignorando le unita' trattenute (il "trattenere" di R2c/operazioni toglie solo le opzioni d'attacco): hook nuovo `amphibiousHeldUnits`, attivo
   SOLO per le nazioni R3a (per l'Asse e per le operazioni LLM nulla cambia). Scartato: correggerlo per tutti (cambierebbe l'Asse).
8. **Carico in posizione**: solo trasporti carichi che arrivano a una zona di sbarco SENZA nemici per una rotta senza nemici (nessuna battaglia
   navale prima dello sbarco) + trasporti vuoti nelle zone della base; niente scorta mossa con l'ondata. Scartato: forzare il passaggio
   (battaglie navali non stimate dal via libera).
9. **Stime del via libera**: vittoria e superstiti medi dal calcolatore di Hard (`ProOddsCalculator`), P80 dal calcolatore vero; rinforzi UK
   = trasporti britannici gia' nelle zone della base nel turno USA (quelli che possono partire nel turno UK) riempiti con le truppe alla base
   meno il presidio di Londra dell'ultimo turno UK. Tra i bersagli col via libera: valore piu' alto, poi vittoria.
10. **Regno Unito**: completa solo un'ondata USA eseguita che non ha preso (solo vittoria >= 70, come da prompt); sbarco da solo solo se
    nel round non c'e' stata un'ondata USA; il rinforzo nel non combattimento usa la stessa routine di carico (`piano`) e non ha soglia.
11. **Testa di ponte → base**: la piu' recente del teatro corrente, tenuta, con la zona peggiore della spola verso di lei <= 40 (stesso
    controllo del teatro aperto). Scartato: diventare base appena presa (il prompt chiede "tenuta").
12. **Campagne**: una per nazione (meccanismo di Impegno); Regno Unito Egitto prima, poi Nord Africa e campagne dalla testa di ponte nella
    stessa scelta (regola di R2b); nessun acquisto senza fabbrica entro 3 via terra (il Regno Unito non ne ha in zona).
13. **Tetto**: vale anche per gli ordini del programma (stessa lista d'acquisto; il carico bilanciato non ne comprerebbe con un trasporto
    fermo e vuoto). "Cosa voleva comprare Hard" NON misurato: servirebbe un secondo acquisto simulato senza tetto (costo, e rischio di
    effetti sul generatore casuale): registrati i fermi vuoti e cosa ha comprato Hard nel turno (esito).
14. **Esiti**: tenuta controllata all'acquisto USA del round dopo (dopo i turni di Italia, Germania e Russia) e di due round dopo; perse in
    mare = id dei trasporti dell'ondata (e di trasporti e carico della spola) assenti all'acquisto USA dopo.
15. **Registro**: tipo in piu' `campagna_testa_di_ponte` (le campagne da una testa di ponte non sono "Africa"); `acquisto_programma` e
    `spola` registrano le decisioni R2c dei programmi (gia' esistenti) per i conteggi.
16. **Regioni delle tabelle**: liste scelte (`impegno.r3a.regioni`); la "base" senza R3a (Hard vs Hard) e' United Kingdom.

### Strategia completa (step R4)

Due blocchi nuovi, ciascuno dietro un interruttore proprio di `StrategaInterruttori` (default dal file dati `stratega-llm.json`
`impegno.r4.assedio_acceso_di_default` / `alleati_r4_acceso_di_default` = **false**: spenti = comportamento di R3a/R2c), entrambi
sopra `impegno` (attivi solo con `impegno` acceso; autoplay `--stratega-acceso Axis=impegno+assedio`, `Allies=impegno+alleati_r4`;
etichette "[con assedio]", "[con alleati_r4]"). Regola comune C (reddito e bonus). Valori in `impegno.r4` (`ConfigR4`), ognuno
`{"valore", "origine"}` ("scelto", "richiesta dello step R4" o "dalla mappa"), nessuno tarato. Nessun cambio al livello LLM, tenute
spente, Russia = Hard. Classi nuove: `ai/proplus/ConfigR4`, `Reddito` (C), `Assedio` (A), `SnodoAlleati` (B, parti pure e Regno Unito);
autoplay `MonitorR4`, `ConfrontoR4`.
- **0 Regola di vittoria** (verificata nel motore): `EndRoundDelegate` (proprieta' "Triggered Victory" = true; "Total Victory" e
  "Honorable Surrender" spente) prova a ogni fine round i trigger di vittoria e chiama `TriggerAttachment.triggerVictory`, che chiude la
  partita solo se il testo `victory` del trigger e' una chiave di `notifications.properties`: sulla mappa non lo e' (3 righe, solo
  dichiarazioni di guerra) ⇒ **nel client di una persona la partita non finisce mai da sola**; il giocatore applica le note della mappa
  ("maintain it for a complete round of play"). L'autoplay finisce quindi con la **lettura delle note** (condizione vera a fine N-1 e
  N ⇒ vittoria al round N) e registra anche la **lettura dell'XML** (primo fine round con la condizione vera: cio' che farebbe il
  trigger se il messaggio esistesse): `riepilogo.json` `vittoria.lettura_xml` / `vittoria.lettura_note` per alleanza
  (`Vittoria.letturaXml`/`letturaNote`), colonna "Lettura XML" nella tabella delle partite complete.
- **A1 Germania** (`Assedio.bersagli`, `livelliGermania`, chiamato da `Impegno.scegliObiettivo`): livello 1 = fabbriche russe
  (`fabbriche_russe` Novgorod, Ukraine, Volgograd: factory_minor dei Russians a inizio partita) di un nemico in guerra; Mosca
  (`capitale_russa` = Russia) a livello 1 solo con nessuna fabbrica rimasta, a livello 0 se il calcolatore di Hard con tutte le unita'
  in portata da' >= `soglia_mosca` 70 nel turno (`vittoriaMosca`); in quel caso l'obiettivo corrente viene chiuso subito
  (`moscaOra`, eccezione all'inerzia di R2b). I territori russi sulla strada sono le tappe (meccanismo di R2b). Senza bersagli (guerra non
  ancora dichiarata, tutto preso) vale la regola di R2b.
- **A2 Rinforzi** (`fabbricheCatturate`, `fabbricaOperazione`): gli ordini dell'operazione tedesca vanno nella fabbrica catturata piu'
  vicina a Mosca (poi le altre in `fabbriche_extra`), il piazzamento verifica la capacita' (`ProPlanPurchase.canPlace`). Mappa: una
  fabbrica catturata produce 3 unita' (factory_minor `canProduceXUnits` 3; factory_major `whenCapturedChangesInto` factory_minor) meno il
  danno. Registro `rinforzo_fabbrica` con l'esito (unita' piazzate per territorio).
- **A3 Bombardamento di Mosca** (`bombardieriDaComprare` all'acquisto, `trattenute`, `bombarda` dall'hook `reviewAttacks`,
  `nonCombattimento`): se Mosca produce (capacita' = 10 − danno > 0) e c'e' una base sicura entro meta' movimento del bombardiere
  (3 territori, contrattacco <= 40), si comprano dalla quota dell'operazione bombardieri fino a coprire la produzione col danno atteso
  (`ceil(produzione / danno atteso)`, danno atteso = (1 − 1/6 antiaerea) x (3,5 + 2) = 4,58, max 2 per turno) e un caccia di scorta se
  a Mosca ci sono intercettori (max 1 per turno); i bombardieri che raggiungono Mosca e possono atterrare dopo sono tolti agli attacchi di
  Hard (`Assedio.trattenute` in `ProPlusAi.purchase`) e nel combattimento entrano come incursione (`ProTerritory.getBombers` di Russia: Hard
  li muove con `isBombing`, il motore chiede il bersaglio e l'AI sceglie la fabbrica), con la scorta (caccia `canEscort`) se ci sono
  intercettori. Nel non combattimento: esito (danno fatto, bombardieri/scorta persi = mandati − ancora su Mosca), bombardieri fermi
  verso la base; al turno tedesco dopo l'esito "unita' prodotte da Mosca" (unita' russe nuove a Mosca). Regole verificate: danno alle
  unita' (`Damage From Bombing Done To Units Instead Of Territories` true), `Use Bombing Max Dice Sides And Bonus` true (bomber d6+2),
  antiaerea propria della fabbrica (`isAAforBombingThisUnitOnly`), intercettori (`Raids May Be Preceeded By Air Battles` true), maxDamage
  20, riparazione a carico della Russia. Hard non lo fa: `ProCombatMoveAi.determineTerritoriesThatCanBeBombed` evita i territori con
  possibili intercettori e le fabbriche con antiaerea.
- **A4 Italia** (`livelliItalia`, `acquistiItalia`, `Programmi` con porto/base italiani): livello 1 Egitto + Nord Africa
  (`italia_livello1`), livello 2 resto dell'Africa e a est dell'Egitto (`italia_livello2`, raggiungibili via terra senza neutrali veri;
  Persia, Northwest Persia, Eastern Persia attaccabili: Italians-Neutral_Allies = Unfriendly_Neutral, archetipo guerra); finche' ce n'e'
  uno nemico solo questi (mai la Russia). Acquisti: l'Africa e' via mare ⇒ niente ordine della campagna; la quota va alla **spola italiana**
  (`porto_italia` Northern Italy, capacita' 10, zone 95/97 a una zona dalla 96; base = prima dell'Asse in `basi_africa_italia`) col
  carico bilanciato degli USA; con Egitto e Nord Africa dell'Asse la quota compra navi (`tipi_flotta_italia` destroyer, cruiser). Le truppe
  della spola sono seguite per id dalla campagna (instradamento verso il raduno una volta in Africa). **Gibilterra dell'Asse NON fatta**
  (facoltativa: rimandata; tipo `gibilterra_asse` riservato nel registro, mai scritto).
- **B1 Snodo** (`SbarcoCoordinato.teatroR4`, `SnodoAlleati.gibilterraUtilizzabile`): teatro SUD con base Gibraltar se e' dell'alleanza e
  nelle sue zone (91, 92) non ci sono navi da guerra nemiche (trasporti puri esclusi), altrimenti NORD (United Kingdom); niente soglia del
  40%, niente inerzia; la base non diventa piu' una testa di ponte (resta Gibilterra o il Regno Unito).
- **B2 Scelta dello snodo** (`viaLiberaR4`, `SnodoAlleati.sceltaSnodo`): ogni round USA, bersagli = `bersagli_africa` (Nord Africa,
  Sardinia, Sicily, Southern Italy) + `bersagli_francia` (Southern France, Normandy Bordeaux) nemici in guerra; per ognuno piano di carico,
  stima e via libera di R3a (vittoria >= 70, contrattacco d'alleanza <= 40), punteggio = tenuta d'alleanza x valore (indice + bonus
  ottenuti + bonus tolti, regola C). Con l'Asse in Nord Africa: le unita' veloci del programma (terra, movimento >= 2) in Marocco se e'
  alleato (scarico) o sul bersaglio nordafricano migliore, il resto sul bersaglio migliore di tutti con trasporti diversi ⇒ MISTO se il
  resto va in Francia, AFRICA altrimenti; senza Asse in Nord Africa tutto sul migliore (AFRICA o FRANCIA). Due ondate (`ondata_africa`
  eseguita prima, poi `ondata`), ognuna con il suo filtro. Registro `snodo_usa` (alternative con i numeri per gruppo AFRICA, FRANCIA,
  VELOCI_AFRICA, RESTO).
- **B3 Forza trattenuta** (`delProgramma`): solo le unita' comprate dal programma di sbarco, seguite per id (`programma_ids` della nazione
  in `Impegno.dopoIlPiazzamento`); la spola USA carica solo quelle; le altre restano a Hard.
- **B4 Regno Unito** (`SnodoAlleati.acquistiSudafrica`, `nord`): PU nell'ordine Londra (presidio caso c), Africa, forza da sbarco: nella
  fabbrica Union of South Africa (factory_minor, 3 unita') fino alla capacita' `tipi_sudafrica` (mech_infantry, armour) finche' l'Asse ha
  territori in Africa o l'Egitto non e' alleato; categoria con fabbrica propria (`ProPurchaseOrders.Mandatory.factory`, nuovo componente
  facoltativo: null = come prima); le unita' (seguite per id `sudafrica_ids`) salgono verso l'Egitto su terra alleata nel non
  combattimento. Nord Africa a tenaglia e tetto ai trasporti di R3a restano.
- **B5 Neutrali a est dell'Egitto** (`neutrali`, `viaMare`): Persia, Northwest Persia, Eastern Persia (Friendly_Neutral per i Britannici:
  si prendono entrando) via terra o con un trasporto britannico che carica un'unita' vicina e la scarica (stesso non combattimento).
- **B6 Sbarramento a sud** (`sbarramento`, `distanzaAsse`): passaggi obbligati dalla mappa `passaggi_sud` Trans-Jordan (unico confine
  terrestre dell'Egitto verso est) e Iraq (Syria confina solo con la Turchia, neutrale vera); sul primo dell'alleanza, con unita' di terra
  dell'Asse entro 3 mosse, il presidio caso c (`presidioMinimo`) con le unita' gia' li' e quelle dei confinanti (mai da Londra/Egitto, mai
  in territori russi).
- **C Reddito e bonus** (`Reddito.guadagno`): guadagno per round = PU del territorio (`pu_territori`) + bonus della nazione ottenuti +
  bonus tolti alle nazioni dell'altra alleanza, dal modello degli obiettivi nazionali della mappa (`obiettivi_nazionali`: tipo
  "ciascuno", "almeno N", "altro" = condizioni non di possesso, che il territorio non cambia). A parita' di livello vince il guadagno
  maggiore (A1, A4: `Assedio.scegli`), nello snodo entra nel valore del bersaglio (B2, C4). Registro con i tre numeri per alternativa.
- **Registro**: tipi nuovi obiettivo_assedio, rinforzo_fabbrica, bombardamento (acquisto e combattimento, esiti con danno, perdite e
  produzione di Mosca), italia_africa, snodo_usa, africa_sudafrica, neutrali_est, sbarramento_sud (gibilterra_asse riservato); motivi
  nuovi nell'elenco chiuso.
- **Autoplay**: `MonitorR4` scrive in ogni round `r4` (proprietari di Mosca, Stalingrado, Leningrado, Ucraina, Egitto, Parigi, Roma,
  Berlino, Londra, Gibilterra; esercito per nazione = unita' di terra; danno della fabbrica di Mosca; unita' piazzate a Mosca dai Russi e
  dall'Asse nelle fabbriche russe catturate; territori dell'Asse dei livelli 1 e 2 italiani; italiani nel sud della Russia; obiettivi
  nazionali attivi con i PU, provati come la fine turno del motore). `ConfrontoR4` scrive "Per configurazione (step R4)" dentro
  "Partite complete": vittorie con IC di Wilson e test esatto di Fisher (da (a) e nuova contro attuale), round della vittoria (note e
  XML), durata; VC Asse, reddito ed esercito per nazione a R4-R20; round di caduta delle citta'; assedio; Italia; bonus; Alleati. Con piu'
  di 12 partite niente sottosezioni per partita. `ConfrontoImpegno` non scrive con partite fino alla vittoria.
- Test: `StrategiaR4Test` (12, Global 1940), `StrategiaR4AutoplayTest` (3).

### Scelte di R4 (fatte da solo, con il perche' e l'alternativa scartata)

1. **Vittoria**: l'autoplay finisce con la lettura delle note (condizione tenuta un round intero), come gia' dallo step PARTITA COMPLETA,
   perche' nel client la partita non finisce mai da sola e il giocatore applica le note; la lettura dell'XML e' registrata accanto.
   Scartato: fermarsi al primo fine round con la condizione (sarebbe la regola del trigger, che sulla mappa non scatta mai).
2. **Interruttori sopra `impegno`**: `assedio` e `alleati_r4` valgono solo con `impegno` acceso (il prompt li vuole "sopra l'impegno"
   / "sostituisce la scelta del teatro di R3a"). Scartato: interruttori indipendenti (senza impegno non ci sono campagne ne' programmi).
3. **A1 livelli**: Mosca al 70% nel turno = livello 0 (prima delle fabbriche) e chiude subito l'obiettivo corrente (eccezione all'inerzia
   di R2b); fabbriche al livello 1, a parita' il guadagno di C; i territori russi sulla strada sono le tappe del percorso, non obiettivi
   propri. Scartato: obiettivi separati per ogni territorio sulla strada (avrebbero rotto la regola "un obiettivo alla volta").
4. **Senza bersagli R4** (prima della guerra con la Russia, o tutto preso) vale la regola di R2b (es. Francia al R1). Scartato: nessun
   obiettivo (la Germania resterebbe ferma i primi round).
5. **A2 capacita'**: la verifica e' quella del piazzamento di Hard (`canPlace`); NON si scavalca l'ordine di `ProPlanPurchase` che mette per
   ultimi i territori di terra "che non si tengono": una fabbrica catturata indifendibile riceve unita' solo se le altre sono piene.
   Scartato: forzare il piazzamento (unita' regalate al contrattacco).
6. **A3 numeri**: danno atteso = (1 − 1/6) x 5,5 = 4,58 per bombardiere (antiaerea propria della fabbrica, 1 colpo su 6 per aereo;
   intercettori non stimati: per loro la scorta); bombardieri necessari = ceil(produzione residua / 4,58) (3 con la fabbrica intatta);
   comprati al massimo 2 bombardieri e 1 caccia di scorta per turno ("scelto"), solo con una base sicura entro meta' movimento (3
   territori); "finche' il danno non blocca la produzione" = capacita' > 0 (danno < 10, non il massimo 20). Atterraggio: un territorio
   alleato non conquistato nel turno entro il movimento residuo (non la sicurezza del territorio: l'atterraggio vero lo decide il non
   combattimento di Hard). Bombardieri tolti agli attacchi di Hard all'acquisto (altrimenti Hard li usa e li perde: visto in prova). Perdite
   = mandati − aerei ancora su Mosca prima dell'atterraggio (il piano memorizzato di Hard sposta unita' dello stesso tipo, non sempre gli
   stessi id). Scartato: contare gli id.
7. **A4 acquisti italiani**: la quota dell'operazione (70% dopo il presidio caso c) va tutta alla spola o alla flotta; la spola usa il
   carico bilanciato degli USA (scorta di cacciatorpediniere compresa) con porto Northern Italy (capacita' 10) e scarico nella prima base
   dell'Asse da Alexandria verso ovest; navi: destroyer e cruiser alternati. Scartato: Southern Italy come porto (produce 3 unita').
8. **A4 livello 2**: territori britannici/francesi d'Africa raggiungibili via terra + Trans-Jordan, Syria, Persia, Northwest Persia,
   Eastern Persia; escluso Iraq (Neutral_Axis: per l'Italia si prende entrando, non si attacca). I neutrali filo-alleati non sono sulla
   rete "conquistabile" della campagna (solo territori di un'alleanza): restano nella lista ma la campagna non li raggiunge.
9. **Gibilterra dell'Asse**: lasciata fuori (facoltativa).
10. **B1**: "navi da guerra nemiche" = navi nemiche che non sono trasporti puri (un incrociatore che trasporta conta); controllate nelle
    zone 91 e 92 a ogni turno USA, senza inerzia. La base non diventa piu' una testa di ponte (lo snodo resta Gibilterra).
11. **B2 Marocco**: le unita' veloci vanno in Marocco se e' alleato (scarico nel combattimento) oppure sul bersaglio nordafricano con la
    via libera migliore; il resto sceglie tra tutti i bersagli con trasporti diversi da quelli dell'ondata africana. AFRICA = tutto su un
    bersaglio africano/italiano; FRANCIA = tutto in Francia; MISTO = veloci in Africa e resto in Francia. "Unita' veloci" = movimento >= 2.
    Valore = indice di R2b + bonus ottenuti + bonus tolti (C4 dentro il punteggio, non come spareggio separato).
12. **B3**: la spola USA carica solo le unita' del programma (altrimenti un trasporto misto non sarebbe ne' trattenuto ne' di Hard).
13. **B4**: "finche' l'Egitto non e' tenuto e l'Asse ha territori in Africa" letto come: si compra finche' l'Asse ha territori in Africa
    (Nord Africa, livello 2, Ethiopia, Italian Somaliland) o l'Egitto non e' alleato. Tipi mech_infantry/armour (6 territori fino
    all'Egitto). Le unita' salgono verso l'Egitto (o il territorio alleato accanto se perso) su terra alleata, mai in territori russi.
14. **B5**: un trasporto britannico non mosso, vuoto, carica un'unita' da un territorio britannico accanto alla sua zona e la scarica nel
    neutrale nello stesso non combattimento.
15. **B6**: passaggi obbligati calcolati sul grafo di terra senza i neutrali veri: Trans-Jordan e Iraq; presidio sul primo dell'alleanza;
    "entro 3 mosse" = distanza di terra <= 3 da un'unita' di terra dell'Asse; nessuna unita' britannica in territori russi per le mosse
    di R4 (quelle di Hard non sono limitate).
16. **C**: obiettivi "altro" (Mediterraneo senza navi, presenza in Egitto, Svezia, commercio con la Russia, lend-lease) non entrano nel
    guadagno per territorio; il bonus "ottenuto" e' solo della nazione che sceglie (non degli alleati). PU incassati nelle tabelle =
    somma dei valori attivi a fine round (approssimazione: il motore paga a fine turno della nazione).
17. **Categoria con fabbrica** (`ProPurchaseOrders.Mandatory.factory`, componente nuovo con costruttore a 3 argomenti invariato): serve
    perche' le preferenze di piazzamento erano per ordine, non per categoria (le unita' del Sudafrica e quelle della forza da sbarco
    finivano nella stessa fabbrica). Hard non da' mai ordini: nessun effetto su Hard.
18. **Trasporti allo snodo**: con unita' del programma ferme a Gibilterra i trasporti USA vuoti nelle zone di Gibilterra restano li' (non
    tornano al porto) e lo sbarco dallo snodo li carica; visto in prova che altrimenti le unita' si accumulavano a Gibilterra senza
    trasporti (attese "NESSUN_CARICO" con 30+ unita'). Scartato: comprare trasporti nuovi a Gibilterra (non c'e' fabbrica).

### Alleati rifatti (step R5)

Interruttore nuovo `alleati_r5` di `StrategaInterruttori` (default dal file dati `impegno.r5.alleati_r5_acceso_di_default` =
**false**: spento = comportamento di prima), sopra `impegno` (autoplay `--stratega-acceso Allies=impegno+alleati_r5`, etichetta
"[con alleati_r5]"). Acceso, per **USA e Regno Unito** sostituisce R3a e `alleati_r4` (`SnodoAlleati.attivo` diventa falso per
loro); la Russia resta Hard (nessuna campagna), la Francia non gioca l'impegno; l'Asse non cambia; livello LLM e tenute invariati.
Valori in `stratega-llm.json` `impegno.r5` (`AlleatiR5.Config`), ognuno `{"valore", "origine"}` ("scelto", "richiesta dello step R5"
o "dalla mappa"), nessuno tarato. Classe nuova `ai/proplus/AlleatiR5`; agganci in `SbarcoCoordinato.Turno` (`r5()`: `inizio`,
`combattimento`, `nonCombattimento`, filtro dei trasporti del programma, base fissa del Regno Unito, unita' partite), `Programmi.Turno`
(`r5()`: solo trasporti del programma, scorta di A3, divieto dei trasporti di B2, `navigaR5`), `Impegno` (Sudafrica B5, quota 70 e
acquisti R5, `casoC`, `costo`), `SnodoAlleati` (`programmaPerId`, `compraSudafrica`), `Reddito.valoreOra`, `RegistroDecisioni` (tipi e
motivi). **Non valgono piu'** (acceso): condizione di tenuta nel via libera, teatro aperto/chiuso, arresto della spola per contrattacco
stimato, tetto ai trasporti (USA mai; Regno Unito solo B2), trattenute di unita' non comprate dal programma, Sudafrica senza condizione.
- **A1 Acquisti USA** (`AlleatiR5.acquistiProgramma`): presidio della capitale (caso c) tolto, 70% al programma col carico bilanciato
  di R2c contato **sui soli trasporti del programma** (id in `programma_ids`), scorta = max(1 nave da guerra per il gruppo se al porto
  non ce n'e', cacciatorpediniere che servono ad A3 per arrivare al 70%) fino a `max_scorta_per_turno` 4. Prima della guerra: trasporti
  carichi fermi sulla costa est (invariato).
- **A2 Rotta** (`rotta`, registro `rotta_usa`): Gibilterra dell'alleanza e zone 91/92 senza navi da guerra nemiche ⇒ snodo Gibilterra
  (teatro SUD), altrimenti base United Kingdom (teatro NORD). Spola (`Programmi.Turno.navigaR5`): il gruppo dei trasporti carichi parte
  solo con almeno `min_navi_nel_gruppo` 1 nave da guerra della stessa zona (fino a 4 con lui) e fa tutto il movimento verso la base per
  zone senza nemici, **senza controllo del contrattacco**; senza scorta resta fermo (trattenuto). I vuoti tornano al porto senza scorta.
- **A3 Battaglia di Gibilterra** (`battagliaPrevista` all'acquisto, `battaglia` nel combattimento USA prima di tutto, `esitoBattaglia`
  nel non combattimento): per ogni zona di Gibilterra con navi da guerra nemiche, le navi USA in portata (non portaerei) contro tutte le
  unita' nemiche della zona; >= 70 ⇒ battaglia (ricalcolata sul tabellone reale); sotto ⇒ niente, il programma compra scorta e le
  ondate vanno al Regno Unito. Esito: mare liberato, navi perse.
- **A4 Presa di Gibilterra** (`presaGibilterra`, `presa_gibilterra`): Gibilterra dell'Asse e mare libero ⇒ sbarco del programma (dalla
  base Regno Unito) con vittoria >= 70.
- **A5 Snodo** (`snodo`, `snodo_usa`): ogni round dalla base corrente; finche' l'Asse tiene Egitto o un territorio del Nord Africa o un
  bonus italiano africano e' attivo (`africaAperta`) le unita' veloci del programma (movimento >= 2) vanno in Marocco se alleato o sul
  bersaglio nordafricano migliore (`bersagli_africa`); il resto (le lente, o tutte quando l'Africa e' chiusa) sul bersaglio di valore
  piu' alto tra `bersagli_resto` (Normandy Bordeaux, Southern France, Sardinia, Sicily, Southern Italy) con vittoria >= 70 sulle forze
  reali; valore = indice + bonus ottenuti + bonus tolti (C di R4); parita' = vittoria. **Nessuna condizione di tenuta** (la tenuta
  stimata e' registrata solo come informazione: `tenuta_stimata_pct_info`). Nessun bersaglio ⇒ ATTESA_ACCUMULO con `parametri.manca`.
  Codici AFRICA / FRANCIA / ITALIA / MISTO.
- **A6 Sbarco e trattenute**: ondate eseguite dal meccanismo di R3a/R4 nel combattimento prima di Hard (africana prima), solo trasporti
  del programma (`filtroTrasporti`); le unita' di terra sbarcate escono da `programma_ids` (`partite`): da quel momento sono di Hard.
  Trattenute (acquisto, combattimento di Hard, carico anfibio di Hard) = unita' del programma non partite, aerei esclusi. Esito dello
  sbarco (preso, perdite) e tenuta dopo 1 e 2 round (solo informazione) anche per l'ondata africana.
- **B1-B2 Acquisti UK**: Londra (caso c) ed Egitto (`presidi_prioritari`) e campagna, poi Sudafrica (B5), poi 70% al programma.
  `difesaPorto`: per ogni zona del porto (109, 110) contrattacco realistico (`Programmi.Turno.vittoriaNemicaMare`) contro navi alleate
  della zona + aerei alleati sulle portaerei della zona + aerei che possono fare scramble verso la zona (`AlleatiR5.scramble`, logica del
  motore `ScrambleLogic`); la zona migliore <= 40 ⇒ difesa: trasporti permessi a programma e Hard; altrimenti la proprieta' del tetto di
  R3a vieta i trasporti a Hard e al programma e il programma compra prima la difesa (il tipo piu' economico tra destroyer e fighter che
  porta la zona <= 40, fighter solo nei posti di scramble liberi della base aerea del porto, max 3; nessuno basta ⇒ quello che scende di
  piu'). Registro `trasporti_mare_difeso` con i numeri per zona.
- **B3 Logoramento** (`logoramento`, `logoramento_uk`; sbarco nel combattimento come "azione_uk" tipo `logoramento`): unita' del
  programma britannico dal porto di casa (base fissa United Kingdom) sul bersaglio di `bersagli_logoramento_uk` di valore piu' alto con
  vittoria >= 70, senza tenuta. `rinforzoUk` nel non combattimento: se un'ondata USA del round ha preso il suo bersaglio, le unita' del
  programma rimaste lo rinforzano.
- **B4**: Egitto (presidio caso c, riconquista), Nord Africa a tenaglia, neutrali a est e sbarramento a sud: meccanismi esistenti
  (`SnodoAlleati.nonCombattimentoUk` attivo anche con R5).
- **B5 Sudafrica** (`AlleatiR5.acquistiSudafrica`): fino alla capacita' solo se un bonus italiano africano e' attivo (`bonus_africani_italiani`:
  North Africa e Roman Empire, valutati sul possesso con `Reddito.valoreOra`), o l'Egitto non e' alleato, o l'Egitto e' in caso c;
  registro `africa_sudafrica` con la condizione vera o `CONDIZIONE_FALSA`.
- **Registro**: tipi nuovi `rotta_usa`, `battaglia_gibilterra`, `presa_gibilterra`, `logoramento_uk`, `trasporti_mare_difeso`,
  `perdite_in_mare` (ai controlli delle unita' in mare: unita' e trasporti persi); motivi nuovi nell'elenco chiuso.
- **Autoplay**: `Monitor` scrive in ogni round `r5.regioni` (unita' di terra di USA, Regno Unito, Germania, Italia per Europa
  occidentale, Italia e isole, Nord Africa, altrove, mare; liste in `impegno.r5.regioni`); `ConfrontoR5` scrive la sottosezione **"R5"**
  di "Partite complete" (vittorie, IC di Wilson, Fisher e1 contro a ed e3 contro e2; sbarchi per periodo e regione divisi programma/Hard;
  trasporti; terra; Gibilterra; Russia e citta'; Italia e Africa; quota PU del programma e attese). Modalita' `[completa]` = 4
  configurazioni x semi 1181-1220.
- Test: `AlleatiR5Test` (11, Global 1940), `ConfrontoR5Test` (4).

### Scelte di R5 (fatte da solo, con il perche' e l'alternativa scartata)

1. **Interruttore sopra `impegno`** (come `assedio`/`alleati_r4`): senza impegno non ci sono programmi. Con `alleati_r4` e `alleati_r5`
   accesi vince R5 (`SnodoAlleati.attivo` falso per USA e UK). Scartato: interruttore indipendente.
2. **Trasporti del programma**: il programma usa solo i trasporti che ha comprato (id) e il carico bilanciato conta solo quelli; i
   trasporti iniziali e quelli comprati da Hard restano a Hard. Scartato: usare qualsiasi trasporto USA (toglieva a Hard i suoi sbarchi).
3. **Trattenute**: unita' del programma non partite, comprese navi (trasporti e scorte, servono alla spola); aerei comprati dal programma
   (difesa del porto) mai trattenuti. "Partite" = di terra scaricate da uno sbarco o da un rinforzo del programma. Scartato: trattenere
   anche le navi solo finche' in porto.
4. **Scorta di A3**: cacciatorpediniere temporanei aggiunti alle navi USA in portata adesso finche' la battaglia arriva al 70% (max 4
   per turno); e' una stima (le navi comprate arrivano dopo). Piu' 1 nave per il gruppo se al porto non ce n'e'. Scartato: stimare la
   flotta tra due turni.
5. **Gruppo della spola**: parte solo con almeno una nave da guerra della stessa zona; i trasporti vuoti tornano senza scorta (sono il
   rischio minore e non devono bloccarsi). Scartato: muovere comunque senza scorta.
6. **Battaglia di Gibilterra**: attaccanti = navi da guerra USA in portata nel turno (non portaerei, non aerei), difensori = tutte le
   unita' nemiche della zona; ogni zona occupata separatamente. Scramble dell'Asse in difesa non stimato. Scartato: includere gli aerei
   USA (atterraggio non verificato).
7. **Base con Gibilterra non utilizzabile**: United Kingdom; da li' A5 continua sui bersagli raggiungibili (Normandy Bordeaux) invece di
   fermarsi. Scartato: nessuno sbarco USA finche' Gibilterra non e' libera.
8. **Africa aperta**: territori "tenuti dall'Italia" letti come dell'Asse (l'obiettivo italiano North Africa conta il possesso
   d'alleanza); bonus africani = North Africa e Roman Empire (contiene Egitto e Gibilterra). Scartato: solo proprieta' italiana diretta.
9. **Unita' veloci con l'Africa aperta ma senza bersaglio al 70%**: restano (accumulo), non vanno col resto. Scartato: mandarle in
   Francia (la regola le vuole in Africa finche' l'Italia la tiene).
10. **Valore e spareggio**: indice di R2b + bonus ottenuti + bonus tolti; a parita' la vittoria piu' alta.
11. **Zona del porto difesa (B2)**: basta la migliore delle zone del porto (109 o 110); il piazzamento di Hard sceglie la zona e non e'
    controllato. Scartato: tutte le zone (avrebbe bloccato quasi sempre).
12. **Difesa comprata**: il tipo piu' economico che porta la zona <= 40; i caccia contano solo nei posti di scramble liberi della base
    aerea del porto (la mappa permette 3 aerei per base); nessuno basta ⇒ quello che abbassa di piu' il contrattacco.
13. **Logoramento UK**: dal porto di casa con i trasporti del programma; bersagli = i costieri NORD di R3a; rinforzo della conquista USA
    con le unita' del programma rimaste (nessuna soglia). Scartato: logoramento anche dal Mediterraneo (il Regno Unito non ha base li').
14. **Sudafrica**: "Egitto in caso c" letto dalla regola 2.6 dell'acquisto del turno; capacita' della fabbrica come in R4.
15. **Perdite in mare**: dai controlli gia' esistenti (trasporti della spola a fine turno e dell'ondata) con una riga `perdite_in_mare`.
16. **Tabelle**: "Hard" = sbarchi del monitor meno quelli del programma (il monitor conta solo territori nemici a inizio turno, il
    programma anche il Marocco alleato: per questo il minimo e' 0).

### Squadra di Gibilterra (step R6)

Interruttore nuovo `squadra_gibilterra` di `StrategaInterruttori` (default dal file dati `impegno.r6.squadra_gibilterra_acceso_di_default`
= **false**: spento = comportamento di prima), sopra `impegno` (autoplay `--stratega-acceso Allies=impegno+squadra_gibilterra`, etichetta
"[con squadra_gibilterra]"). Acceso vale SOLO per gli USA e sostituisce per loro R3a, `alleati_r4` e `alleati_r5`; Regno Unito, Russia e
Francia **giocano come Hard** (`SquadraGibilterra.esclusa` dentro `Impegno.attivo`). Per gli USA usa i meccanismi di R5 (`AlleatiR5.attivo`
vero per gli USA con R6: programma per id, battaglia A3, presa A4, snodo A5, sbarchi A6) con acquisti, trattenute e movimento propri.
Valori in `stratega-llm.json` `impegno.r6` (`SquadraGibilterra.Config`, ognuno `{"valore","origine"}`: "dalla mappa", "richiesta dello step
R6", "scelto"; nessuno tarato) con il blocco informativo `mappa` (costi, capienze, navi iniziali, rotta). Stato nella proprieta' di R3a
(`Pro+ stratega r3a: Allies`, oggetto `r6`: `fase` costruzione/in_viaggio/attesa/arrivata, `squadra` id → tipo, `iniziali`, `piano`,
`acquisto_turno`, `scorte_spola`, `partenza_round`, `arrivo_round`, PU).
- **Regole della mappa verificate** (script sull'XML `ww2eur40_2nd_edition.xml`): costi fanteria 3, artiglieria 4, carro 6, meccanizzata 4,
  caccia 10, tattico 11, trasporto 7, sottomarino 6, cacciatorpediniere 8, incrociatore 12, portaerei 16, corazzata 20; trasporto 5 posti
  (fanteria 2, artiglieria/carro/meccanizzata 3); portaerei 2 aerei; navi USA iniziali in Atlantico: zona 101 1 incrociatore + 1 trasporto;
  fabbriche Eastern e Central United States major (10 unita'), entrambe sulla 101; harbour di Eastern US: +1 movimento alle navi (trasporto,
  sottomarino, cacciatorpediniere, incrociatore, portaerei, corazzata); rotta 101 → 102 → 103 → 91 = 3 zone (un turno col bonus), 92 a 4;
  prima della guerra 103/106 vietate (la squadra parte solo in guerra; guerra al piu' tardi dopo il piazzamento USA del R3); corazzata e
  incrociatore `canBombard`. Bombardamento nel motore: ogni nave `canBombard` del giocatore nella zona da cui parte lo sbarco (senza
  battaglia navale li') bombarda (`BattleDelegate.addBombardmentSources`).
- **A Costruzione (R1-4)**: PU = 100% del turno (`SquadraGibilterra.pu`, nessun presidio: `capitalGuardThreshold` = 100 per gli USA ⇒ Hard
  non difende capitale e fabbriche prima della squadra; `presidio_porto` 0). Ordine (`costruisci`): carichi dei trasporti posseduti, trasporti
  ciascuno col carico (fanteria + artiglieria), cacciatorpediniere, portaerei e poi i suoi caccia, incrociatore, sottomarino, corazzata;
  una voce che non entra nei PU rimasti si salta (una successiva piu' economica puo' entrare); obiettivo raggiunto ⇒ altri trasporti pieni.
  Limite di unita' = capacita' della fabbrica del porto. Navi iniziali delle zone del porto adottate al primo acquisto (squadra +
  `programma_ids`). Le unita' comprate dal programma nei round di costruzione (navi e aerei) entrano nella squadra (`dopoIlPiazzamento`).
- **A4/C4 Trattenute**: squadra (aerei compresi) + unita' del programma non sbarcate, nel combattimento (acquisto) e nel non combattimento.
- **B1 Partenza** (`partenza` all'acquisto, `muovi` nel non combattimento): parte se in guerra con Germania o Italia E (completa O round >=
  `round_arrivo` − turni di viaggio + 1); turni = distanza / movimento della nave piu' lenta col bonus del porto. Un gruppo per zona (navi +
  carico) per la rotta piu' corta senza nemici, quanto permette il movimento; gli aerei seguono la portaerei. Registro `squadra_partenza`
  (composizione) e `squadra_arrivo` (navi nella zona base `91 Sea Zone` e nessuna nave da guerra nemica).
- **B2 Battaglia**: zona base con navi da guerra nemiche ⇒ vittoria di navi da guerra + aerei della squadra che arrivano (portata col bonus
  del porto se non ancora mossi) >= 70 ⇒ battaglia nel combattimento (ricalcolata sul tabellone reale; i trasporti seguono nel non
  combattimento se il mare e' liberato), altrimenti attesa nella zona confinante libera piu' vicina (`ATTESA_ZONA_ACCANTO`), rivalutata il
  round dopo. Dopo l'arrivo le battaglie per 91/92 sono quelle di R5 (A3).
- **B3 Presa**: Gibilterra dell'Asse e zona base libera ⇒ sbarco di R5 (A4) >= 70 col sostegno della squadra. **Corretto un difetto di R5**:
  il codice `PRESA` non era nell'elenco dei motivi ⇒ ogni sbarco per prendere Gibilterra lanciava un'eccezione e annullava il turno R5 degli
  USA (con `alleati_r5` acceso lo sbarco A4 non e' MAI avvenuto nelle run di R5).
- **B4 Base**: arrivata, la squadra resta in 91 (`raduna`: navi da guerra e trasporti vuoti della squadra rientrano, gli aerei tornano sulla
  portaerei); la spola scarica a Gibilterra se alleata, altrimenti i trasporti restano carichi nelle zone di Gibilterra.
- **C1 Sostegno** (round >= 5, `pressione`): PU = 80% di (PU − presidio caso c); vittoria nemica realistica sulla squadra nella sua zona
  (`Programmi.Turno.vittoriaNemicaMare` con navi e aerei della squadra); finche' > 40 si aggiunge un'unita' alla volta tra `tipi_sostegno`
  quella che abbassa di piu' per PU (caccia solo nei posti liberi delle portaerei), max 4 per turno; entrano nella squadra.
- **C2 Spola** (`spola`): truppe in attesa >= posti ⇒ coppie complete (trasporto + fanteria + artiglieria), posti > truppe ⇒ truppe; una
  scorta (cacciatorpediniere, `scorte_spola`, mai della squadra) quando si comprano trasporti o ce ne sono al porto e al turno dopo non
  restera' una scorta al porto. Gruppi carichi e vuoti viaggiano solo con una nave da guerra non della squadra (`navigaR5` con scorta anche al
  ritorno). Prima dell'arrivo nessun trasporto salpa: si caricano solo i trasporti del programma al porto.
- **C3 Sbarchi**: lo snodo di R5 (A5) dalla base Gibilterra; l'ondata principale ("resto") e la presa contano gli aerei della squadra che
  possono attaccare e tornare sulla portaerei (2 x distanza <= movimento) e le navi `canBombard` che raggiungono la zona di scarico (al
  massimo una per unita' di terra se la mappa lo limita); eseguito: dopo lo scarico le navi vanno nella zona e gli aerei attaccano.
- **0 Calcolatore** (`ProPlusAi`): `prepareData` attende la copia del calcolatore (`setGameData(...).get`, max 120 s); a inizio di
  acquisto/movimento/piazzamento `attendiCopie` attende la fine del lavoro in background del pool comune (copie avviate da altre AI, worker
  rimasti dopo una stima fallita). Vale per tutte le voci Pro+ (solo attese: nessuna decisione cambia).
- **D Quota dell'Asse**: proprieta' `Pro+ stratega impegno quota: <alleanza>` (`Impegno.setQuota`, autoplay `--quota-operazione Axis=80`,
  etichetta " [quota 80]"); assente = `quota_pu_operazione` del file (70). Sostituisce `cfg.quotaPu()` nei 5 usi di `Impegno`.
- **Registro**: tipi nuovi `squadra_costruzione`, `squadra_partenza`, `squadra_arrivo`, `acquisto_pressione` (piu' `battaglia_gibilterra`,
  `presa_gibilterra`, `snodo_usa`, `sbarco`, `perdite_in_mare` gia' esistenti); motivi nuovi PRESA, COSTRUZIONE, OBIETTIVO_COMPLETO,
  PARTENZA_COMPLETA, PARTENZA_ROUND, ARRIVO, ATTESA_ZONA_ACCANTO, SOSTEGNO, SPOLA_COPPIE, SPOLA_TRUPPE.
- **Autoplay**: `ConfrontoR6` scrive la sottosezione **"R6"** di "Partite complete" (esiti con Fisher f1/a, f3/e2, g/e2; squadra per partita e
  distribuzione dell'arrivo; Gibilterra; ondate del programma; sbarchi per periodo/regione, terra, Russia e citta', trasporti e perdite di R5;
  quota PU dal R5); le tabelle dell'assedio di g sono in "Per configurazione (step R4)" accanto a e2. `[completa]` = 5 configurazioni x semi
  1221-1260 (a, f1, e2, f3, g), campo `quota` nella matrice.
- Test: `SquadraGibilterraTest` (12, Global 1940 con fabbrica major al porto), `ConfrontoR6Test` (4).

### Scelte di R6 (fatte da solo, con il perche' e l'alternativa scartata)

1. **R6 dentro la macchina di R5** (programma per id, snodo, ondate, battaglie, presa) invece di un modulo separato: meno codice nuovo e le
   stesse stime; scartato: riscrivere sbarchi e battaglie.
2. **Gli altri Alleati come Hard** = l'impegno spento per loro (lo Stratega senza chiave gioca come Hard); scartato: lasciarli su R3a.
3. **Zona base 91** (lato atlantico, 3 zone dal porto); 92 resta controllata dalle battaglie di R5. Scartato: base 92 (4 zone, due turni).
4. **Carico** fanteria + artiglieria (7 PU per 5 posti); scartato carri (9 PU).
5. **Aerei della portaerei** = caccia (difesa 4, 10 PU); scartato il tattico.
6. **Navi iniziali** = navi USA nelle zone del porto al primo acquisto (101: incrociatore e trasporto); il caccia iniziale di Eastern US NON e'
   contato (lo step parla di navi).
7. **Voce che non entra nei PU**: si salta alla successiva, il resto (meno di una voce) va a Hard; scartato: risparmiare i PU (Hard li
   spenderebbe comunque nel suo acquisto).
8. **Senza presidio** nei round 1-4 realizzato con la soglia di guardia della capitale a 100 per gli USA (vale anche per la guardia della
   capitale nel non combattimento di Hard); scartato: lasciare la difesa urgente di Hard (in prova Central United States "a rischio 100%" si
   prendeva 12 PU su 35 al R1).
9. **Partenza anticipata** = solo se il viaggio dura piu' di un turno (col bonus del porto dura 1 ⇒ si parte a R5, o prima se completa e in
   guerra). La squadra completa e in guerra a R4 parte a R4 e arriva a R4 (lettura letterale di B1).
10. **Battaglia della squadra**: attaccanti = navi da guerra e aerei della squadra che arrivano (trasporti esclusi, seguono nel non
    combattimento); difensori = tutte le unita' nemiche della zona; scramble dell'Asse non stimato (come R5).
11. **Zona d'attesa**: la confinante con la base senza nemici piu' vicina alla squadra.
12. **Sostegno**: un'unita' alla volta con il calo maggiore della vittoria nemica per PU, max 4 per turno ("scelto"); le unita' comprate
    arrivano dopo (stima, come la scorta di R5).
13. **Scorta della spola**: cacciatorpediniere separati dalla squadra (la squadra resta a Gibilterra); se ne compra uno quando servira' al
    turno dopo. In prova la regola "una scorta se non ce n'e' entro 2 zone dal porto" bloccava la spola a round alterni (la scorta restava a
    Gibilterra): corretta prima del push.
14. **Ritorno dei vuoti con scorta** (C2 "e ritorno"): senza scorta i vuoti restano fermi; con unita' del programma in attesa a Gibilterra
    restano allo snodo (regola di R4) per lo sbarco.
15. **Sostegno agli sbarchi solo per l'ondata principale e la presa** (non per l'ondata africana delle unita' veloci): le stesse navi non
    possono stare in due zone.
16. **PRESA aggiunto ai motivi**: corregge anche R5 (alleati_r5), che non e' una voce di default; segnalato.
17. **Punto 0 per tutte le voci Pro+**: le attese non cambiano le decisioni; Hard (`ProAi`) non e' toccata.

### Trasporti protetti (step R6b)

Corregge il programma USA di `squadra_gibilterra` (stesso interruttore, spento di default = comportamento di prima; acceso vale solo per
gli USA, Regno Unito, Russia e Francia giocano come Hard; codice dell'Asse, livello LLM e tenute invariati). Classe nuova
`ai/proplus/TrasportiProtetti` (config `impegno.r6b` di `stratega-llm.json`: `soglia_trasporti` 40, `round_pericolo` 3, `zona_rientro`
91, `seconda_fabbrica` Central United States, `max_scorta_spola_per_turno` 1; nessun valore tarato). Agganci: `AlleatiR5.migliore`
(bersagli in ordine di valore, `primoProtetto`), `AlleatiR5.snodo`/`presaGibilterra` (protezione salvata nell'ondata), `SbarcoCoordinato.Turno`
(`zonaScarico` usata da `piano`, `scorteUsate`, ricontrollo e scorta nell'esecuzione delle due ondate), `SquadraGibilterra.raduna`
(sostituita da `TrasportiProtetti.raduna`), `SquadraGibilterra.pressione` (scorta della spola solo se serve, seconda fabbrica, conto delle
truppe), `Programmi.Turno` (`attaccoRealistico` che restituisce anche gli attaccanti, spola R6b: niente rientro dei vuoti nella spola, carico
anche dalla seconda fabbrica, partenza in gruppo con `TrasportiProtetti.naviga`), `Impegno` (ordine `tipi_programma_extra` +
`fabbrica_programma_extra` = categorie "programma <tipo> seconda fabbrica" con fabbrica propria).
- **A1 regola unica** (`TrasportiProtetti.valuta`): difensori a fine turno = unita' navali alleate della zona (meno quelle che partono) +
  navi in arrivo (il carico non conta) + aerei alleati sulle portaerei della zona e quelli che possono fare scramble verso di lei
  (`AlleatiR5.aereiInDifesa`); attacco = TUTTE le unita' nemiche che raggiungono la zona (`Programmi.Turno.attaccoPieno`: opzioni
  d'attacco di Hard di tutti i nemici, SENZA la quota A3 del contrattacco realistico di R5) col calcolatore di Hard; sicura con vittoria
  nemica <= 40, <= 20 se nella zona
  unita' USA hanno perso TUV in difesa negli ultimi 3 round (memoria del pericolo delle soste sicure, `pericolo`). Vale per ondate,
  spola e rientri; le truppe a terra restano sacrificabili.
- **A3/B1 ondate** (`proteggi`, all'acquisto USA nello snodo e nella presa di Gibilterra): per il bersaglio di valore piu' alto con
  vittoria >= 70 prima la zona di scarico del piano, poi le altre zone confinanti senza nemici (in ordine di nome); in ogni zona il piano
  rifatto con quella sola zona (`zonaScarico`), la vittoria dello sbarco rifatta se il carico cambia (sotto 70 la zona salta), i trasporti
  con le navi che bombardano da li', poi la scorta minima: una nave da guerra della squadra alla volta (portaerei escluse; navi che
  raggiungono la zona nel turno, non gia' scorta di un'altra ondata ne' di vuoti in rientro), quella che abbassa di piu' la vittoria nemica
  (un candidato per tipo). Esiti SICURA / SCORTATA / ZONA_CAMBIATA; nessuna zona sicura = RINUNCIA e si passa al bersaglio successivo per
  valore (`AlleatiR5.primoProtetto`). Nel combattimento (`primaDelloSbarco`) la zona e' ricontrollata sul tabellone reale (non sicura =
  ondata annullata, RINUNCIA); dopo lo scarico (`dopoLoSbarco`) la scorta va nella zona e resta li' con i trasporti (voce `r6b.scorte`
  nello stato di R3a).
- **B2-B3 rientro** (`raduna`, non combattimento USA con la squadra arrivata, al posto del raduno di R6): le scorte del turno restano;
  altrove, per zona, navi da guerra della squadra + trasporti vuoti del programma + scorte della spola partono insieme verso la 91 e si
  fermano nella zona piu' lontana raggiungibile dove A1 vale (nessuna = fermi); le zone con trasporti carichi del programma non sono
  toccate (le navi restano col carico); nelle zone di Gibilterra (91, 92) i vuoti restano se a Gibilterra aspettano truppe del programma
  (le carica l'ondata del turno dopo), altrimenti tornano al porto con soste sicure.
- **C1 truppe ferme al porto, causa**: nei 40 log f1 di R6 le truppe del programma non restano al porto (dopo il carico del turno 0,8 in
  media; "caricate" = "pronte" quasi sempre). Gli 11-15 del registro erano il campo `truppe_in_attesa` di `acquisto_pressione`: contato in
  POSTI (fanteria 2, artiglieria 3: 3+3 unita' = 15) e all'acquisto, cioe' PRIMA del carico dello stesso turno (sono le truppe piazzate al
  turno prima); i 2-3 trasporti vuoti erano quelli comprati con loro. Unita' di Hard escluse gia' in R6 (filtro per id). Corretto il conto:
  `truppe_in_attesa` in unita', `posti_truppe_in_attesa` in posti, nel registro `spola` `truppe_rimaste_al_porto` e
  `trasporti_vuoti_programma_al_porto` DOPO il carico. Il blocco vero della spola in R6 era altrove: 650 "gruppo fermo in 91" (vuoti
  senza scorta fuori squadra) e 82 "gruppo fermo in 101" in 40 partite.
- **C2 spola**: i trasporti carichi del programma di una zona partono tutti insieme con le navi da guerra del programma di quella zona
  (anche quelle della squadra rimaste al porto) verso la 91 (`naviga`, soste solo sicure); scorta comprata (1 cacciatorpediniere) solo se
  la 91 non e' sicura per un trasporto con la squadra che c'e' (`serveScortaSpola`).
- **C3 PU in coppie fino all'80%**: il limite era il posto (10 unita' al porto: 3 coppie + scorta); le truppe che non entrano al porto vanno
  nella seconda fabbrica (Central United States, confinante con la 101) e caricano da li' (`spola` con `maxNavi` = posti del porto).
- **C4**: i rinforzi di R4 (corazzata, caccia, trasporti carichi) partono a R5 con la spola in un solo gruppo (navi della squadra al porto
  nel gruppo dei carichi); gli aerei raggiungono la portaerei come in R6.
- **D pannello**: caselle "Assedio" e "Squadra di Gibilterra" nel pannello Stratega (`StrategistPanel`), salvate nel profilo
  (`ProfiloStratega.assedio`/`squadraGibilterra`); `Stratega.registra` accende `impegno`+`assedio` per l'Asse e `impegno`+`squadra_gibilterra`
  per gli Alleati (salvo spenti esplicitamente nella partita).
- **Registro**: tipi nuovi `trasporti_sicurezza` (ondata, ricontrollo, partenza della spola: zona, difensori e attacco realistico per
  tipo, vittoria nemica, soglia, esito), `scorta_ondata` (navi andate e rimaste nella 91), `rientro_trasporti` (RIENTRO, RIENTRO_PARZIALE,
  FERMO), `attacco_subito` (scritto dal `Monitor` dell'autoplay intorno al passo di battaglia del nemico: zona, attaccanti, difensori,
  perdite dei due lati per tipo, trasporti USA persi carichi/vuoti, carico perso; `RegistroDecisioni.scriviEsterna`; nelle partite di
  Matteo senza autoplay NON c'e'). Nelle righe `squadra_costruzione`/`acquisto_pressione` anche `squadra_ora` e `navi_usa_in_91`.
- **Autoplay**: `ConfrontoR6b` scrive la sottosezione **"R6b"** di "Partite complete" al posto di "R6" quando il registro ha righe
  `trasporti_sicurezza`; sotto ogni configurazione la riga "(R6)" letta da `proplus-autoplay/src/main/resources/r6-riferimento.json`,
  calcolato con lo stesso codice sulle 200 partite di R6 (proprieta' di sistema `r6b.esporta=<file>` per rigenerarlo con `confronto`).
  `[completa]` = stesse 5 configurazioni, semi 1261-1300.
- Test: `TrasportiProtettiTest` (11, Global 1940).

### Scelte di R6b (fatte da solo, con il perche' e l'alternativa scartata)

1. **Attacco pieno, non la quota A3**: prima versione con il contrattacco realistico di R5 (quota A3); nella prova locale f1 seme 1261 lo
   sbarco su Sardinia (zona 95) era stimato al 8,2% di vittoria nemica (contati 1 bombardiere + 1 caccia) e l'Italia ha attaccato con
   bombardiere, 2 caccia e sottomarino affondando corazzata, incrociatore e 3 trasporti. Corretto prima del push: tutte le unita' in
   portata (`attaccoPieno`). Nella seconda prova (14 round) 0 trasporti del programma persi fino al R13, 2 rinunce, 1 zona cambiata.
   Scartato: tenere la quota (stima ottimista proprio dove i trasporti venivano affondati).
2. **Memoria del pericolo** riusata dalle soste sicure (3 round, soglia dimezzata a 20) solo per le perdite USA in difesa nella zona;
   scartato: perdite di qualsiasi alleato.
3. **Portaerei mai scorta** (i suoi caccia devono atterrarci dopo il sostegno allo sbarco); scorta = cacciatorpediniere, incrociatori,
   corazzate, sottomarini della squadra. Un candidato per tipo a ogni passo (la stima e' cara).
4. **Zone alternative** in ordine di nome dopo quella del piano, anche con scorta (A3 punto 2 letto come "zona sicura, se serve con la
   scorta"); la vittoria dello sbarco ricalcolata se il carico cambia.
5. **Rinuncia a un bersaglio** = ordine per valore (poi vittoria) tra quelli >= 70; nessun bersaglio protetto = accumulo come in R5.
6. **Ricontrollo nel combattimento** con la scorta salvata: l'ondata e' annullata se nel frattempo la zona non e' piu' sicura.
7. **B2 letterale**: una nave che scorta vuoti non ancora rientrati non puo' scortare una nuova ondata (meno navi disponibili, ma
   trasporti mai soli).
8. **Vuoti nella 92** con truppe a Gibilterra restano (caricano dallo snodo); senza truppe tornano al porto come quelli della 91.
9. **Seconda fabbrica** per le sole truppe (le navi restano nella fabbrica del porto: un trasporto messo nella 89 dalla fabbrica di Central
   United States non sarebbe nelle zone del porto). Scartato: comprare meno coppie (la quota resterebbe sotto l'80%).
10. **attacco_subito dal monitor dell'autoplay**: il gioco non ha un aggancio durante i turni nemici che dia gli attaccanti per tipo e le
    perdite (i registri di battaglia hanno solo i TUV); scartato: modificare il motore o l'AI dell'Asse (vietato).
11. **Riga "(R6)" delle tabelle** da un file di riferimento calcolato offline con lo stesso codice sulle partite di R6 (gli stessi numeri
    del riepilogo R6 dove la misura esisteva; "-" dove R6 non aveva il dato, es. attacchi subiti, rientri, composizione a R4/R5).

### Compiti (step P1)

Cambio d'impostazione dopo R6/R6b/R6c (nessuna vittoria in piu'): niente ricette per nazione, un meccanismo unico guidato dai dati.
Interruttore `compiti` (sotto `impegno`, lato Alleati; default dal file `compiti.json` `compiti_acceso_di_default` = **false**: spento =
comportamento di prima, Hard e le altre voci invariate). Autoplay `--stratega-acceso Allies=impegno+compiti`, etichetta "[con compiti]";
pannello: casella "Compiti (USA)". Acceso, l'impegno dell'alleanza e' sostituito: le nazioni con un compito nel file lo giocano (in P1 solo
gli Americans), Regno Unito, Russia e Francia giocano come Hard; `squadra_gibilterra`, `italia_convoglio`, `alleati_r4`, `alleati_r5`
restano nel codice (spenti nelle run di P1). L'Asse non cambia.
- **Dati** (`compiti.json`): alleanza → direzione (testo: "negare Il Cairo, poi Roma o Parigi/Berlino"), `nazioni_attive`, per nazione
  `porto`, `fabbriche_truppe` e la lista ORDINATA dei risultati: R1 `controllo_e_flotta` (Gibraltar dell'alleanza E navi da guerra della
  nazione nella 91 senza nemici e con la regola A1 <= soglia; traguardo R6; `mantieni`: se Gibilterra si perde torna in corso), R2 `scelta`
  (ITALIA → Southern Italy, FRANCIA → France; tenuta 3 round), R3 `presa` (la capitale della direzione dell'alleanza, vista prima nemica;
  traguardo indicativo R8 = primo sbarco verso la capitale). Parametri: soglia d'attacco 70, soglia dei trasporti 40 (quella esistente, con la
  memoria del pericolo di R6b), quota 100% fino al primo risultato poi 80% (parametri esistenti di R6), tipi MARE destroyer/cruiser/battleship/
  carrier/fighter (caccia solo nei posti liberi delle portaerei), truppe infantry/artillery, max 6 unita' per stima MARE, max 16 truppe per la
  stima TERRA, 10 PU per turno di DISTANZA, margine di cambio bersaglio 10 PU, presidio della capitale a 40%. Nessun valore tarato.
- **Esecuzione** (`Compiti.Turno`, all'acquisto sul tabellone reale): esiti del turno prima (trasporti e navi persi = `perdite_in_mare`),
  risultati raggiunti / mancati / persi (`compito_risultato`, controllati anche a fine non combattimento), direzione (`compito_direzione`, ogni
  3 round), bersagli del risultato in corso e loro ostacoli (`Risposta.Bersaglio`): **MARE** = vittoria nemica a fine turno nella zona di
  sbarco/base con TUTTA la flotta, gli aerei imbarcati e i trasporti (regola A1 di R6b: tutte le unita' nemiche in portata, scramble) oltre la
  soglia, e/o flotta nemica nella zona non battuta al 70%; misura in PU = acquisto stimato un'unita' alla volta (sotto); flotta nemica nella
  zona battibile = ostacolo nominale (TUV nemico x probabilita' di perdere, min 1 PU) con risposta ATTACCO_FLOTTA. **TERRA** = difensori del
  bersaglio contro truppe caricate + pronte al porto + unita' confinanti + caccia imbarcati (bombardamento delle navi), truppe mancanti fino
  al 70%. **CAPACITA** = posti delle truppe pronte (+ quelle da comprare) contro i posti liberi di TUTTI i trasporti posseduti (anche vuoti e
  fermi). **DISTANZA** = turni di flotta e trasporti (x 10 PU). Bersagli: R1 = Gibilterra (sbarco se dell'Asse) + zona 91; R3 = la capitale
  (sbarco se costiera, via terra da una testa di ponte tenuta se interna) e i territori costieri nemici confinanti via terra (teste di ponte;
  per una capitale interna la loro somma include la TERRA della capitale). Scelta (`Risposta.decidi`): ottenibile ⇒ ESEGUI; altrimenti il
  bersaglio attuale salvo uno con ostacoli minori di oltre 10 PU (CAMBIO_BERSAGLIO); flotta nemica battibile ⇒ ATTACCO_FLOTTA; poi per
  ostacolo dal piu' grande: MARE ⇒ ACQUISTO_MARE + SCORTA, TERRA ⇒ ACQUISTO_TERRA, CAPACITA ⇒ ACQUISTO_CAPACITA, DISTANZA ⇒ AVVICINAMENTO.
- **Acquisti** (ordini obbligati `ProPurchaseOrders`, proprieta' `Pro+ compiti ordine: <nazione>`, quota minima = PU ordinati): MARE un'unita'
  alla volta, quella che abbassa di piu' l'ostacolo per PU (vittoria nemica oltre la soglia + vittoria mancante contro la flotta nemica);
  se una sola unita' non lo sposta (vittoria saturata al 100%), al primo passo tutte le unita' di un tipo che il budget permette, poi il TUV
  swing; ci si ferma quando la zona e' tenibile / la flotta battibile o finiscono i PU. TERRA: fanteria e artiglieria alternate; CAPACITA:
  trasporti solo per i posti che mancano (`Risposta.trasportiDaComprare`). Navi alla fabbrica del porto, truppe al porto fino alla capienza,
  poi nella seconda fabbrica. Hard non compra trasporti per la nazione nei turni in cui il compito non ne compra (`Pro+ compiti niente
  trasporti a Hard`); la difesa critica della capitale resta di Hard. PU non spesi dal compito = Hard.
- **Mosse**: combattimento prima di Hard (`Compiti.combattimento`): attacco alla flotta battibile (ricontrollata sul tabellone reale, navi
  e caccia delle portaerei in portata), sbarco sul bersaglio ottenibile (carico al porto se serve, scorta che arriva nella zona, sicurezza
  A1 e vittoria ricontrollate, scarico, unita' confinanti, caccia imbarcati), attacco via terra di una capitale interna dalle teste di ponte.
  Non combattimento prima di Hard: esiti (battaglia, sbarco), carico delle truppe pronte, **convoglio** (il gruppo principale di trasporti
  carichi e tutta la flotta si fermano insieme nella zona piu' lontana del percorso che entrambi raggiungono e che possono tenere; nessuna
  ⇒ insieme nella meno esposta), trasporti carichi rimasti verso la sosta, vuoti verso il porto con soste sicure, scarico sulla testa di ponte
  tenuta, caccia sulle portaerei; guardia minima di navi da guerra per i trasporti che restano in una zona (`muoviGruppo`). Trattenute da
  Hard: tutte le unita' navali della nazione, gli aerei in mare, le truppe a bordo, le truppe pronte al porto fino ai posti dei trasporti, le
  truppe sulle teste di ponte del bersaglio.
- **Registro** (`impegno-decisioni.jsonl`): `compito_stato` (all'acquisto: risultato, ottenibile, bersaglio scelto con gli ostacoli e i
  numeri, `tipi_ostacolo`, `risposte`, `acquisti`, perche', alternative scartate; nel non combattimento motivo `MOSSE_NON_COMBATTIMENTO` con le
  mosse), `compito_acquisto` (ostacolo, comprato, PU, vittoria nemica prima → dopo, trasporti posseduti/vuoti/fuori porto), `compito_direzione`
  (conti per ITALIA e FRANCIA, scelta, fino a che round), `compito_risultato` (RAGGIUNTO / MANCATO / PERSO), `compito_battaglia` (+ esito
  vinta/persa), `sbarco` (+ esito preso), `perdite_in_mare`; `attacco_subito` dal monitor.
- **Autoplay**: `MonitorP1` (acquisti USA per tipo e round dagli id nuovi dopo il piazzamento; round degli attacchi USA a Southern Italy e
  France; presa USA = proprietario cambiato nel passo di battaglia USA da un nemico a un non nemico; per round `p1` = unita' di terra USA per
  regione con base Gibraltar, trasporti e navi USA). Blocco `p1` del `riepilogo.json` (`ConfrontoP1.blocco`, anche per gli USA di Hard):
  `r1_round`, `risultati_raggiunti`, `traguardi_mancati`, `direzione`, `direzione_round`, `direzioni`, `cambi_direzione`, `sbarchi_compito`,
  `primo_sbarco_capitale_round`, `primo_sbarco_usa_verso` (monitor), `attacchi_usa`, `prese_usa`, `acquisti_usa_dal_r5` (navi da guerra,
  aerei, trasporti, truppe, round), `turni_compito`, `turni_mare`, `turni_mare_con_risposta`, `turni_mare_con_acquisto_o_attacco`,
  `turni_mare_senza_risposta`, `battaglie_navali_usa`, `trasporti_usa_persi` (totale dal monitor, carichi/vuoti dagli attacchi subiti),
  `per_round` R8/R12/R16. Sezione "P1" di "Partite complete" (`ConfrontoP1.write`): vittorie con IC di Wilson e Fisher (p1 contro e2, p2
  contro a), criteri 1-7 per configurazione, regioni e trasporti per round. `[completa]` = a, p2, e2, p1 x semi 1341-1380.
- Test: `CompitiTest` (13: dati, nessuna nazione o nome della mappa nel motore, risposta scelta, cambio bersaglio col margine, niente
  trasporti nuovi con posti sufficienti (regola pura e acquisto sul tabellone), direzione tenuta 3 round (regola e tabellone), acquisto MARE
  per PU, interruttore spento = niente, ostacoli della base con i numeri e flotta battibile attaccata, casella del pannello), autoplay
  `ConfrontoP1Test` (2).

### Scelte di P1 (fatte da solo, con il perche' e l'alternativa scartata)

1. **Codice nuovo invece di estendere la macchina R5/R6** (`SbarcoCoordinato`/`AlleatiR5`/`SquadraGibilterra`): quella macchina e' a ricette
   (squadra fissa, coppie, rinuncia) e intrecciata per nazione; riusati solo i pezzi generici: regola A1 (`TrasportiProtetti.valuta`, attacco
   pieno di `Programmi.Turno`), scramble, calcolatore, registro, ordini d'acquisto. Scartato: aggiungere un ramo "compito" dentro R5/R6.
2. **`compiti` sostituisce l'impegno dell'alleanza** (UK, Russia, Francia = Hard, come chiede il perimetro). Scartato: lasciare R3a a UK/Russia.
3. **Unita' di misura comune = PU equivalenti** (MARE = acquisto stimato, TERRA = truppe, CAPACITA = trasporti, DISTANZA = 10 PU per turno)
   per sommare e confrontare gli ostacoli (direzione, cambio bersaglio, ordine degli acquisti). Scartato: confrontare solo vittorie (non si
   sommano con capacita' e distanze).
4. **Flotta nemica battibile nella zona = ostacolo MARE nominale** (TUV x probabilita' di perdere, min 1 PU) con risposta ATTACCO_FLOTTA:
   cosi' compare nel registro. Scartato: non contarla (in prova risultava "nessun ostacolo" con navi nemiche nella zona).
5. **Acquisto MARE a blocco quando una nave non sposta la vittoria** (saturata al 100%): in prova R1-R2 l'ostacolo da 300 PU non comprava
   nulla. Scartato: niente acquisto finche' la zona non migliora da sola.
6. **Convoglio** (flotta e trasporti carichi fermi insieme nella stessa zona tenibile): in prova la flotta andava avanti da sola e i trasporti
   carichi restavano al porto (nessuna sosta sicura per loro soli). Scartato: flotta prima e trasporti dopo con soste sicure (prima versione).
7. **(Superata da P2-bis: divieto tolto del tutto)** **Divieto dei trasporti a Hard solo nei turni in cui il compito non ne compra**: con il divieto sempre attivo le opzioni d'acquisto
   perdevano i trasporti anche per gli ordini del compito (in prova "6 trasporti comprati" a turno, 0 arrivati). Scartato: divieto sempre.
8. **Truppe pronte = tutte le unita' di terra trasportabili nelle fabbriche delle truppe oltre il presidio** (anche quelle comprate da Hard):
   la capacita' conta ogni truppa che puo' partire. Il presidio della capitale e' 0 se nessun nemico la raggiunge (USA). Scartato: solo le
   truppe comprate dal compito (in R6b-bis restavano ~80 unita' ferme in patria).
9. **Capitale interna (France) bersaglio solo con una testa di ponte tenuta o unita' confinanti**: in prova France senza testa di ponte
   (DISTANZA 60) batteva le teste di ponte raggiungibili. Le teste di ponte includono la TERRA della capitale nella loro somma.
10. **SCORTA conta come risposta a MARE** (tutta la flotta si muove con i trasporti e si ferma solo dove la zona tiene), come da elenco del
    prompt; nel riepilogo c'e' anche la colonna piu' severa "con acquisto o attacco". **Guardia**: non una regola "Gibilterra", ma la regola
    generica che nessuna nave lascia trasporti fermi in una zona che senza di lei non tiene.
11. **R1 controllato anche a fine non combattimento** (la flotta arriva nel non combattimento: senza il controllo il risultato risultava
    raggiunto solo al round dopo).
12. **Presa USA nel monitor = proprietario cambiato nel passo di battaglia USA da un nemico** (France liberata torna ai francesi, non agli
    USA). Scartato: proprietario = Americans (non conterebbe mai France).

### Livello alleanza (step P2)

Sopra i compiti di P1, stesso interruttore `compiti` (default spento; acceso: Americans **e British** giocano il compito, Russia e
Francia Hard, Asse invariato; casella del pannello "Compiti (USA + Regno Unito)"). Codice generico (`Alleanza`, `ValoreDirezione`,
regole pure in `Risposta`): nazioni, direzioni, teatri e risultati stanno in `compiti.json` (versione 2). Con l'alleanza senza
`direzioni` nei dati il motore e' quello di P1 (ramo `Alleanza.ha` falso).
- **Dati**: `alleanze.Allies.nazioni_attive` = Americans, British; `tenuta_direzione_round` 3; `direzioni`: MEDITERRANEO (capitali
  Southern Italy; teatro Nord Africa, isole, penisola, Grecia, Creta; contributori Americans) e FRANCIA (capitali France poi Germany;
  teatro Normandy Bordeaux, Holland Belgium, Southern France, Denmark, Western Germany, France, Germany; contributori Americans,
  British). USA: R1 `controllo_e_flotta` Gibilterra (come P1), R2 `direzione_alleanza`, R3 `testa_di_ponte` (condiviso, `mantieni`),
  R4 `presa` (prima capitale della direzione non dell'alleanza). Regno Unito (quota 80% sempre): U0 `tenuta` United Kingdom
  `vincolo`, U1 `tenuta` Egypt, U2 `testa_di_ponte` `solo_direzioni` FRANCIA. Parametri nuovi: `soglia_tenuta` 40, `round_accumulo_max`
  2, `round_a_bordo_max` 2, `peso_urgenza_pu` 30, `ostacoli_minimi_pu` 10, `tipi_difesa` infantry.
- **Direzione** (`Alleanza.scegliDirezione`, al primo turno di una nazione del compito nel round, ogni 3 round): analisi COMBINATA
  (`Compiti.Turno` con `squadra` = nazioni del compito; le unita' di un'altra nazione entrano nelle stime come unita' temporanee
  della nazione di turno), sempre al turno di una nazione in guerra con l'altra alleanza (gli USA neutrali al R1-R3 passano: conta il
  Regno Unito nello stesso round). OSTACOLI = la somma minima di P1 (MARE, TERRA, CAPACITA, DISTANZA) tra le teste di ponte candidate del
  teatro (territori dell'altra alleanza, costieri; le capitali successive alla prossima escluse) e i bersagli di `presa` della prossima
  capitale. VALORE (`ValoreDirezione`, tutto letto dalla mappa) dei prossimi risultati = {testa di ponte migliore, capitale}:
  territori 2 x produzione (tolta al nemico e data all'alleanza); capitale = produzione della nazione nemica che la perde (o di
  quella alleata che la riprende); obiettivi nazionali (`RulesAttachment.getNationalObjectives`, parte di proprieta'
  `getOwnershipTest`) che saltano al nemico o si attivano per l'alleanza; urgenza = `peso_urgenza_pu` x citta' della condizione di
  vittoria nemica (trigger `victory` della mappa, condizione con piu' citta') sul teatro e in gioco (presa al nemico o alleata e
  minacciata dall'attacco realistico) / citta' che mancano al nemico. Scelta = miglior rapporto valore / max(ostacoli,
  `ostacoli_minimi_pu`) (parita': ostacoli minori). Riga `alleanza_direzione` (per direzione valore, ostacoli, rapporto, voci del
  valore, bersaglio; scelta; fino a quale round).
- **Teste di ponte prese** (`aggiornaPrese`): un territorio dei teatri nemico al primo controllo della partita e visto dell'alleanza
  all'inizio di un round; `visto` >= 2 = ancora alleato alla fine del round dopo ⇒ R3/U2 raggiunti (persi se nessuna e' piu'
  dell'alleanza). Un territorio alleato perso e ripreso (Il Cairo) non e' una testa di ponte.
- **Risultato condiviso** (`Alleanza.condivisoDelRound`, al primo contributore del round; contributori = nazioni della direzione col
  risultato condiviso in corso): per ogni candidato la zona di sbarco dell'analisi combinata, per nazione in ordine di turno cio' che
  puo' mettere a terra ora (`Turno.forzaOra`: trasporti carichi che arrivano + truppe pronte al porto, unita' confinanti, aerei delle
  portaerei, bombardamento, zona sicura A1), chi lo prende (il primo con vittoria >= 70 e zona sicura, o via terra con le unita'
  confinanti), superstiti medi + cio' che i contributori successivi sbarcano nello stesso round contro il contrattacco realistico
  (`Alleanza.contrattacco`: `ProTerritoryManager` con il territorio preso, quota impegnata `StimaUnica.impegno` CONQUISTA, il piu' caro
  prima), truppe mancanti fino a <= `soglia_tenuta`, scambio di perdite (swing della presa - swing del contrattacco). Decisione
  (`Risposta.decidiCondiviso`): ottenibile ⇒ CONGIUNTO (contrattacco minore); dopo 2 round di accumulo ⇒ LOGORAMENTO (miglior scambio
  tra quelli prendibili) o NESSUNO; altrimenti ACCUMULO (il bersaglio dell'accumulo resta lo stesso). Riga
  `alleanza_risultato_condiviso` (territorio, zona, forze sbarcabili per nazione, contrattacco, truppe mancanti, round di accumulo,
  decisione, alternative). Al turno di ogni contributore (`Alleanza.bersaglio`) si ricontrolla sullo stato reale: territorio gia'
  dell'alleanza ⇒ RINFORZO (scarico nel non combattimento, `scaricaSu`); nemico ⇒ presa se vince (CONGIUNTO: se tiene con i
  contributori successivi; LOGORAMENTO: comunque); ACCUMULO ⇒ acquisti TERRA (le truppe mancanti) e convoglio verso la zona.
- **Rilascio a Hard (D)** (`Risposta.uso`, `piano.uso`, `Compiti.usate`): FLOTTA (navi da guerra, aerei in mare), SBARCO (trasporti,
  truppe a bordo e pronte), TERRA_VICINA (truppe accanto al bersaglio). Base R1: FLOTTA (+ SBARCO se il territorio va preso);
  testa di ponte: FLOTTA+SBARCO solo con CONGIUNTO/ACCUMULO/LOGORAMENTO, niente con NESSUNO; capitale: tutto, TERRA_VICINA solo nei
  primi 2 round di accumulo. Il resto (e i PU non spesi) a Hard. Truppe a bordo da 2 round (`a_bordo`, `limiteABordo`): scaricate su
  terra alleata accanto (prima il teatro), riga `compito_a_bordo`.
- **Regno Unito**: risultati continui `tenuta` (`Turno.tenuta`, riga `compito_tenuta`) serviti ogni turno prima del risultato in
  corso: alleato e attacco realistico > 40% ⇒ DIFESA (unita' proprie confinanti e aerei che ci arrivano entrano nel non
  combattimento, `difendiTenute`; truppe comprate solo in una fabbrica propria nel territorio o accanto, altrimenti PU a Hard);
  perso ⇒ RIPRESA via terra se vince >= 70 (`attaccoTerra`), altrimenti accumulo. Vincolo U0 non rispettato ⇒ nessun PU e nessun
  risultato in corso (Hard difende la capitale). U2 vale solo con FRANCIA (`solo_direzioni`); con MEDITERRANEO il resto e' di Hard.
- **CAPACITA** (con il livello alleanza): posti al massimo per la forza da sbarco piu' grande delle stime (`max_truppe_stima` = 16
  truppe, 32 posti), non per tutte le truppe in patria; poi la regola di P1 (trasporti posseduti anche fermi e vuoti contati prima).
- **Autoplay**: `MonitorP2` (a fine round: Egypt dell'Asse, truppe USA/UK a bordo, per gli sbarchi USA del round britannici sullo
  stesso territorio e alleato a fine round, per quelli del round prima ancora alleato), blocco `p2` del `riepilogo.json`
  (`ConfrontoP2.blocco`): `direzione_per_round`, `round_per_direzione`, `prima_direzione`, `direzione_prevalente`, `scelte_direzione`,
  `decisioni_condivise`, `sbarchi_logoramento`, `sbarchi_compito_congiunto`, `sbarchi_usa` (con `britannici_fine_round`,
  `alleato_round_dopo`), `sbarchi_usa_totale`, `sbarchi_usa_tenuti_round_dopo`, `sbarchi_congiunti*`, `sbarchi_usa_con_francia*`,
  `sbarchi_congiunti_con_francia*`, `round_egitto_asse`, `round_con_fotografia`, `per_round` R8/R12/R16 (`a_bordo_usa/uk/totale`,
  `usa_mediterraneo_nord_africa`, `trasporti_uk`, `trasporti_uk_inattivi`, `reddito_italia`), `cadute` (roma, berlino, mosca),
  `trasporti_usa_persi`. Sezione "P2" di "Partite complete" (`ConfrontoP2.write`). `[completa]` = a, p2, e2, p1 x semi 1381-1420.
- Test: `CompitiTest` (19: dati di USA, Regno Unito e alleanza; nessun nome nel motore anche in `Alleanza`/`ValoreDirezione`;
  direzione sul tabellone con valore, ostacoli, voci e tenuta 3 round; rapporto valore/ostacoli; valore letto dalla mappa;
  condiviso: accumulo al massimo 2 round poi logoramento, a bordo al massimo 2 round; forze combinate di USA e Regno Unito; rilascio
  a Hard; Regno Unito U0/U1 prima, U2 solo con FRANCIA), autoplay `ConfrontoP2Test` (1).

### Scelte di P2 (fatte da solo, con il perche' e l'alternativa scartata)

1. **Formula della direzione = valore / max(ostacoli, 10 PU)**, valore = PU a round dei prossimi risultati (testa di ponte con meno
   ostacoli + capitale): territori x2, capitale (reddito di chi la perde o la riprende), obiettivi nazionali che cambiano, urgenza
   (30 PU per citta' della vittoria nemica in gioco sul teatro / citta' che mancano al nemico). Rispetta il principio di Matteo: se la
   Germania rinforza il Mediterraneo crescono gli ostacoli MED e vince la FRANCIA; se l'Italia e' sola e Il Cairo minacciato cresce
   il valore MED. Scartato: valore - ostacoli (somma di grandezze diverse: PU a round contro PU una tantum) e pesi diversi per voce.
2. **I conti dell'alleanza li fa la prima nazione del compito IN GUERRA nel round** (al R1-R3 gli USA sono neutrali con tutti,
   anche con Regno Unito e Francia: dal loro punto di vista valore 0 e ostacoli infiniti, visto nella prima prova; e i dati AI degli
   USA contano come nemico ogni non alleato, Regno Unito compreso: con il punto di vista britannico e i dati americani il calcolatore
   riceveva unita' britanniche sia tra gli attaccanti sia tra i difensori, eccezione "Attackers and defenders collections must be
   distinct" vista nella seconda prova). "Dell'alleanza" letto dalle alleanze dei dati, non dallo stato di guerra. Scartato: punto di
   vista britannico con i dati AI americani.
3. **Unita' delle altre nazioni come unita' temporanee della nazione di turno** nelle stime d'attacco combinate (una battaglia ha un
   solo attaccante). E' una stima per gli ostacoli; le decisioni d'esecuzione (presa, rinforzo) usano le forze reali di ogni nazione.
4. **Ottenibile = un contributore prende da solo + gli altri rinforzano nello stesso round**: gli USA attaccano nel combattimento, il
   Regno Unito (dopo) scarica nel non combattimento sul territorio preso. Due nazioni non possono attaccare insieme nello stesso turno.
   Anche la presa via terra (unita' gia' a terra accanto) conta come presa: in prova al R12 gli USA avevano 33 unita' in Normandia e
   la decisione era ACCUMULO per mancanza di carico.
5. **Testa di ponte = territorio del teatro nemico al primo controllo della partita**: in prova Il Cairo perso e ripreso dal Regno
   Unito risultava "testa di ponte tenuta" e mandava gli USA alla capitale senza piede in Europa. Scartato: proprietario originale
   (la Normandia e' francese in origine).
6. **Le capitali successive alla prossima non sono teste di ponte** (in prova la FRANCIA aveva come "testa di ponte" Berlino, con il
   valore della capitale tedesca). Southern Italy resta candidata: e' la prossima capitale del Mediterraneo.
7. **Accumulo contato in round dalla prima decisione ACCUMULO**, anche se in un round nessun contributore ha potuto comprare
   (vincolo): la regola chiede "senza attese lunghe". Dopo 2 round senza nessuno che possa prendere: NESSUNO (unita' a Hard) e
   l'accumulo riparte. Scartato: contare solo i round con acquisti.
8. **CAPACITA limitata a 32 posti (16 truppe = `max_truppe_stima`)**: in prova con la regola di P1 USA e Regno Unito compravano 1-6
   trasporti a round per portare tutte le truppe in patria (anche quelle di Hard); con il tetto alle sole truppe mancanti (2-4) gli
   USA restavano con 2 trasporti e portavano 4 unita' alla volta nel Mediterraneo (1-3 sbarchi a partita in 3 prove). Scartate
   entrambe.
9. **U1 senza fabbrica vicina = solo mosse**: il Regno Unito non ha fabbriche in Egitto o accanto; i PU di U1 si spendono solo in
   una fabbrica propria nel territorio o confinante, altrimenti restano a Hard (DISTANZA registrata). Scartato: comprare una fabbrica
   (il piazzamento di fabbriche non passa dagli ordini di acquisto) o caccia in patria (2 turni, non "l'ostacolo del turno").
10. **Vincolo U0 non rispettato = nessun PU al compito e nessun risultato in corso** (la difesa critica della capitale e' gia' di
    Hard e precede gli ordini): il "minimo indispensabile" e' non togliere nulla alla difesa quando la capitale non regge.
11. **Truppe a bordo da 2 round scaricate su terra alleata accanto** (prima il teatro, poi altro): poi sono di Hard. Scartato:
    riportarle in porto (altri 1-2 round a bordo).

### Citta' da tenere e peso del ponte (step P3)

Interruttore `regno_unito_p3` (sotto `compiti`, default dal blocco `p3` di `compiti.json` = **spento**; spento = P2-bis).
Autoplay `--stratega-acceso Allies=impegno+compiti+regno_unito_p3`, etichetta "[con regno_unito_p3]"; pannello: casella
"Regno Unito: Il Cairo e ponte" (accende anche Compiti e Impegno). Codice generico `ai/proplus/CittaPonte` (nessun nome di
nazione o territorio: test). Dati `compiti.json` `p3`: per nazione `citta` (Egypt) e `sostituisce` (U1, U2: il compito non
li esegue piu'; U0 resta); parametri `peso_ponte_attacco` 20, `forza_ponte_rinforzo` 0,5, `vittoria_attacco_minaccia` 70,
`max_turni_fabbrica` 4, `raggio_trasporti_nemici` 3, `tipo_truppa` infantry, `margine_riserva_pct` 50; soglie esistenti `soglia_tenuta` 40 e
`soglia_attacco` 70.
- **A, peso del ponte** (al turno della nazione, `CittaPonte.ponte` all'acquisto): teste di ponte del round = territori
  del continente (almeno un vicino di terra) dove un'ALTRA nazione attiva dell'alleanza (`nazioni_attive`: gli USA) ha
  combattuto in questo round (`BattleRecords`) o che erano nemici nella fotografia del round (`p3_proprietari`, scritta al
  primo turno di una nazione del compito nel round, prima delle sue mosse: per gli Alleati gli USA) e ora hanno sue unita'
  di terra. Prese (alleate) ⇒ ordini di ammassamento di Hard (`ProPlusTuning.stagingOrders`, uniti a quelli esistenti):
  il territorio e le zone di mare accanto, forza 0,5 (meta' della miglior destinazione del turno; la difesa, Londra
  compresa, e' pianificata prima e non legge questi valori). Attaccate e non prese ⇒ +20 alla priorita' d'attacco di Hard
  (`attackPriorityPlanBonus`, come un obiettivo di piano). Nessuna unita' trattenuta; senza teste di ponte niente cambia.
  Proprieta' `Pro+ p3 ponte: <nazione>` (round, attacco, rinforzo).
- **B, la citta'** (`CittaPonte.acquisto` all'acquisto, `combattimento` e `nonCombattimento` prima di Hard): minaccia =
  attacco realistico esistente (`Alleanza.contrattacco`) con lo **schermo navale**: la parte che arriva per mare conta per
  la probabilita' che lo schermo cada (zone accanto alla citta' raggiungibili da un trasporto nemico entro 3; nessuna nave
  da guerra alleata = 0; con navi = 1 - vittoria nemica A1 nella zona). B1 riserva minima: unita' proprie nella citta' e
  nei territori alleati accanto (la capitale esclusa), le piu' forti in difesa prima, finche' la minaccia <= 20% (`margine_riserva_pct` 50% della soglia; tutte se
  non basta): fuori dal combattimento di Hard (`Compiti.trattenute`), quelle nella citta' ferme anche nel non
  combattimento; eccezione: attacco alla fonte della minaccia (terra nemica o zona di mare con i trasporti) con vittoria
  >= 70 e citta' che regge dopo, solo con la citta' minacciata (eseguito dal compito prima di Hard). B2 non combattimento:
  via terra, aerei che ci atterrano, poi via mare (`pianoMare`: ogni trasporto proprio in portata, carico gia' o vuoto che
  carica truppe proprie su una costa alleata non confinante via terra con la citta' e non la capitale, scarico nella
  citta'; zone con nemici escluse), fino a minaccia <= 40%. B3 citta' persa: via terra + anfibio (stesso piano, combattimento)
  se vittoria >= 70. B4 se 1-3 non bastano (proiezione all'acquisto): truppe mancanti nella fabbrica propria piu' vicina in
  turni di viaggio (`fabbriche`: terra = distanza su territori alleati, mare = zone/2), tetto = produzione, trasporto solo
  se la via e' il mare e nella zona della fabbrica non ce n'e'; poi **consegna** (`p3_consegna`, `p3_trasporti`): i trasporti
  vuoti accanto alla fabbrica caricano, i carichi della consegna vanno verso la citta' fermandosi solo in zone sicure (A1) e
  scaricano quando arrivano. PU non usati = Hard (la quota del Regno Unito resta 80%).
- **Registro**: `ponte_peso` (dopo il non combattimento di Hard, `ProPlusAi.registerCityAndBridgehead`: teste di ponte,
  peso, unita' britanniche nuove sulla testa di ponte via mare/terra, attaccata da noi, perche'; codici NESSUNA_TESTA /
  PESO_SEGUITO / PESO_IGNORATO), `cairo_tenuta` (stato TENUTO/MINACCIATO/PERSO, attacco realistico prima, dopo le leve, a
  fine turno; riservate; piano via mare; attacco alla minaccia; ripresa; mosse via terra/aria/mare con trasporti e
  partenze; acquisto con fabbrica, turni, PU; stato del turno prima).
- **Autoplay**: `MonitorP2` scrive anche `uk_egitto` per round; blocco `p3` del `riepilogo.json` (`ConfrontoP3.blocco`):
  `egitto_asse_fine_round` (1-4), `round_egitto_asse`/`round_con_fotografia`, `uk_in_egitto_r1`, `turni_citta`,
  `portate_in_egitto_via_mare/terra/aria`, `pu_cairo`, `unita_riservate_totale`, `attacchi_alla_minaccia`, `riprese`,
  `turni_con_teste_di_ponte`, `turni_peso_seguito`, `uk_mandate_teste_di_ponte(_via_mare)`, `sbarchi_alleati`,
  `sbarchi_alleati_con_britannici`, `..._noti_round_dopo`, `..._ancora_alleati` (sbarchi USA del monitor P2),
  `unita_sbarcate_usa_uk`, `trasporti_uk_r12`, `regno_unito_perso(_round)`, `esercito_r12`. Sezione "P3" del
  `riepilogo-generale.md` (`ConfrontoP3.write`: vittorie con Wilson, Fisher contro e2 e contro p1). `[completa]` = e2, p1,
  p3 x semi 1461-1500 (120 partite, costo API 0).
- Test: `CittaPonteTest` (12), `ConfrontoP3Test` (2).

### Scelte di P3 (fatte da solo, con il perche' e l'alternativa scartata)

1. **Peso d'attacco 20 e forza di rinforzo 0,5**: 20 = il peso degli obiettivi piu' alti dei piani esistenti (sposta la
   scelta tra sbarchi equivalenti senza rendere vincibile un attacco perso); 0,5 = la forza esistente dei rinforzi prioritari
   dello Stratega. La difesa di Hard (e di Londra) e' pianificata prima degli ordini di ammassamento. Scartato: un bonus
   d'attacco anche sulle teste di ponte prese (non serve: sono alleate) e un "bersaglio forzato" (sarebbe una ricetta).
2. **Teste di ponte = combattimento di un alleato del compito nel round o territorio nemico alla fotografia del round con
   sue unita' ora**: i registri delle battaglie coprono "attaccato e non preso"; la fotografia copre le prese senza battaglia.
   La fotografia e' presa al primo turno di una nazione del compito (gli USA), non a inizio round (prima gioca la Germania,
   che puo' essere umana). Alleati = le altre nazioni attive (gli USA): la Russia combatte ogni round sul suo fronte e
   avrebbe tirato le truppe britanniche verso est. "Continente" = territorio con un vicino di terra (le isole no).
3. **Schermo navale come probabilita'** (minaccia = terra + (con sbarchi - terra) x probabilita' che lo schermo cada):
   le navi britanniche contano senza ignorare che l'Asse puo' attaccarle prima di sbarcare. Scartato: ignorare gli sbarchi
   con navi in zona (troppo ottimista).
4. **Riserva minima per aggiunta** (le piu' forti prima, prima quelle gia' nella citta'): e' il "minimo che serve"; tutte se
   non basta (la citta' e' l'obiettivo). Attacco alla minaccia solo con la citta' minacciata (con la citta' tenuta Hard e'
   gia' libero di attaccare con le unita' non riservate).
5. **Via mare scelta solo se piu' veloce della terra** per la fabbrica (in prova il Sudafrica era raggiungibile anche via
   terra in Africa: il primo codice non comprava il trasporto per quello).
6. **Registro dopo il non combattimento di Hard** (nuovo aggancio in `ProPlusAi.move`, solo righe): "Hard ci ha mandato
   unita'?" si vede solo dopo le sue mosse.
7. **U1 e U2 sostituiti, non modificati**: con l'interruttore spento il codice di P2-bis gira identico (test).
8. **Nel non combattimento restano ferme TUTTE le unita' proprie nella citta' (aerei compresi: nella seconda prova al
   R3 l'attacco realistico e' passato dal 27% all'83% durante il non combattimento di Hard) e, con minaccia > meta' soglia
   all'inizio della mossa, anche quelle nei territori confinanti; lo schermo navale li' non conta**: nella prima prova
   (seme 1461, R2) la citta' "tenuta" al 9% all'acquisto era all'80% dopo il non combattimento di Hard, che aveva tolto 2
   unita' da Egypt e svuotato i vicini (via di terra aperta: solo terra 7% → 38%) e spostato la flotta. Hard muove dopo il
   compito, quindi il minimo calcolato prima delle sue mosse non regge. Scartato: ricalcolare la minaccia su un tabellone
   ipotetico (costoso, il gestore delle opzioni nemiche andrebbe ricostruito per ogni prova).
9. **Riserva minima con margine: attacco realistico entro il 50% della soglia (20%), `margine_riserva_pct`**: nella seconda
    e terza prova Egypt e' caduto a fine R3 con la riserva calcolata al 40%: all'acquisto 7% (tutte le unita'), riserva al
    limite (39%), poi Hard ha mosso le unita' libere di Egypt e dei vicini e a fine turno l'attacco era al 97%. Il minimo
    calcolato prima delle mosse di Hard non tiene conto di quelle mosse. Scartato: riservare sempre tutte le unita' in Egypt
    (toglierebbe a Hard l'offensiva in Libia anche senza minaccia).
10. **Teste di ponte solo su territori dell'altra alleanza** (alla fotografia del round, o ora se attaccati): nella prima
   prova contavano anche i neutrali presi dagli USA (Venezuela, Colombia, Spagna...).

### Tre indicazioni a Hard (step P4)

Regola uscita da P1-P3: per gli Alleati funziona solo cio' che si AGGIUNGE a Hard (niente divieti, tetti, sequestri, ricette).
Tre indicazioni indipendenti, ognuna col suo interruttore lato Alleati dello Stratega (default spento, dal file `p4.json`),
indipendenti da `impegno` e `compiti`: autoplay `--stratega-acceso Allies=usa_pronti` (`norvegia_presto`, `russia_fronte`,
combinabili con `+`), pannello: caselle "USA pronti prima della guerra", "Norvegia presto", "Fronte russo" (accendono solo il loro
interruttore). Con i tre spenti lo Stratega senza chiave = Hard (`NudoHardTest`, test `IndicazioniP4Test`: ogni aggancio risponde
come `ProTuning.DEFAULT`). Nessun nome di nazione o territorio nel codice (test sul sorgente): nazioni, round, territori e
relazioni stanno in `p4.json`.
- **Diagnosi A** (log di Hard con `ProLogger` su stderr, partite Hard vs Hard semi 1501-1502, R1-R7): (1) da neutrali gli USA
  contano come nemico ogni giocatore NON alleato (`ProUtils.getEnemyPlayers` = non alleati): i britannici (relazione
  "Neutrality") sono gli attaccanti contro cui il passo `defend_land` compra difensori ("Eastern United States ... enemyAttackers
  = armour/artillery/bomber/infantry owned by British"), il passo `land` vede la costa come fronte (enemyDistance 1, Canada) e
  la zona 101 "needDefenders" per la flotta britannica: 35 PU in fanteria/artiglieria a R1-R3. (2) In guerra (R4) TUTTI i
  territori di piazzamento USA hanno `strategicValue` 0 (`findWaterValue`: solo nemici entro 3 zone e capitali/fabbriche nemiche
  per rotta marittima; `findLandValue`: nessun nemico per terra): i passi `land` e `sea` non comprano, tutto va a `remaining`
  (5 bombardieri a R4); i trasporti partono a R5 quando il valore della zona 101 diventa appena positivo (0,0097: 8 trasporti).
  Quindi l'ipotesi del prompt ("nessun bersaglio raggiungibile") e' giusta per la guerra, ma da neutrali il blocco e' piu' grave
  (gli alleati futuri visti come nemici); la sola "vista di guerra" porta Hard a comprare bombardieri come a R4 (prova locale).
- **A `usa_pronti`** (`GuerraVicina`): nei round fino a `guerra_dopo_il_round` (3) in cui la nazione non e' ancora in guerra con
  TUTTI i futuri nemici (la condizione della mappa; una dichiarazione anticipata dell'Italia a R2 lascia la guerra incompleta), Hard
  pianifica acquisto e piazzamento su una COPIA della partita con le relazioni del trigger della mappa (dati: Germans/Italians War,
  British/French Allied, Neutral_Allies Friendly_Neutral, Neutral_Axis Unfriendly_Neutral): `ProPlusAi.purchaseInWarView` chiama
  `AbstractProAi.purchase` con la copia e il giocatore della copia; il delegato d'acquisto reale riceve le regole tradotte per nome
  (`GuerraVicina.delegato`; riparazioni per id); il turno del diario e' aperto prima sul dato reale; dopo, il piano d'attacco e le
  mosse di fabbrica pianificati sulla copia sono dimenticati (`forgetStoredCombatMove`, `forgetStoredFactoryMove`): i movimenti
  restano quelli della nazione neutrale. In piu' le zone di mare di piazzamento valgono le coste nemiche entro `raggio_zone_mare`
  (6) zone, produzione dimezzata per zona x `fattore_costa` (0,1, la scala di Hard), se piu' del valore di Hard
  (`placeTerritoryValue`); questo SOLO valore (senza vista di guerra) anche nei `turni_di_guerra_con_valore_mare` (1) turni dopo
  (scelta 2). Hard decide il mix (scorta per la superiorita' navale locale, trasporti, truppe).
- **B `norvegia_presto`**: per la nazione dei dati (British) nei round `dal_round`-`al_round` (1-4) il territorio (Norway) ha
  `peso` 20 nella priorita' d'attacco di Hard (`attackPriorityPlanBonus`, come piani e ponte di P3; il massimo tra i pesi).
- **C `russia_fronte`** (`FronteCasa`): C1 fabbriche proprie non capitale nei territori d'origine (proprietario originale =
  la nazione, fabbrica, non capitale: trovate dalla mappa) +20 alla priorita' di difesa del non combattimento se proprie
  (`defensePriorityBonus`), +20 alla priorita' d'attacco se di un nemico in guerra. C2 all'inizio del turno (acquisto: Hard pianifica
  il combattimento sulla copia all'acquisto) i bersagli con unita' nemiche dentro o accanto a un territorio d'origine con scambio
  stimato (`estimateAttackBattleResults` con il massimo delle unita') > 0: soglie desiderata 80 / minima 55 (Hard 90 / 65,
  `targetAttack(Min)WinPercentage`); non scartati per `defensive_stance` se l'attacco realistico del nemico sulla capitale, tolte
  le unita' che possono partire per l'attacco, vince <= 40% (`keepsAttackInDefensiveStance`). C3 riparazioni: il minimo `r` per cui
  la capacita' `max(0, piena - (danno - r))` basta alle unita' comprabili con i PU restanti (`(pu - r) / costo minimo per unita'`,
  1 PU per punto riparato) (`repairDamage`).
- **Registro** (`impegno-decisioni.jsonl`): `usa_pronti` (ACQUISTO_NEUTRALE: acquisti per passo di Hard, valore delle zone,
  posseduti; PRIMO_TURNO_DI_GUERRA: trasporti, navi da guerra, truppe a bordo e caricabili; ACQUISTO_VALORE_MARE), `norvegia_presto`
  (PESO_ATTIVO: priorita' di Hard, candidato, scartato con motivo, attacco con unita'/vittoria stimata, proprietario a fine turno),
  `russia_fronte` (FRONTE: fabbriche al fronte e proprietari, contrattacchi candidati con vittoria/scambio stimati, capitale regge,
  priorita' e scarto di Hard, tenuti in difensiva, attacco e esito, riparazioni con danno/riparato/risparmiato). Priorita' e scarti
  letti da un rubinetto sul registratore (`IndicazioniP4.tap`, solo con un interruttore acceso), gli attacchi da `reviewAttacks`.
- **Autoplay**: `MonitorP4` (`round[].p4`: proprietari di Norway, Novgorod, Ukraine, Volgograd, Russia, Southern Italy, Germany;
  esercito di terra in TUV di Russia e Germania; attacchi russi del round = unita' russe nelle battaglie dopo il combattimento russo e
  unita' nemiche uccise nelle battaglie russe). Blocco `p4` (`ConfrontoP4.blocco`): `usa_sbarcate_cumulate.{5,6,8,10}.{nord,
  mediterraneo,totale}` (Mediterraneo = regioni R5 italia_isole + nord_africa), `round_primo_sbarco_usa_6` (stesso territorio e
  round, -1 = mai), `trasporti_usa`/`navi_da_guerra_usa` `{3,4,5}` (da `round[].p1`), `norway_alleata {3,4,6}`, `reddito_tedesco
  {4,6}`, `russe_fine_round.<territorio>.{4,5,6,8}`, `attacchi_russi.{3..8}`, `pu_riparazioni_russe` per round, `esercito_tuv
  {6,8,10}`, `cadute` (mosca, roma, berlino), `mosca_oltre_r14`, `regno_unito_perso`, `registro` (conteggi delle righe). Sezione
  "P4" (vittorie e Mosca oltre R14 con Wilson e Fisher contro il riferimento; tabelle A, B, C).
- Test: `IndicazioniP4Test` (11), `ConfrontoP4Test` (2).

### Scelte di P4 (fatte da solo, con il perche' e l'alternativa scartata)

1. **A = vista di guerra sulla copia + valore delle zone di mare**: la diagnosi mostra due blocchi; la sola vista porta Hard a
   comprare bombardieri (prova locale seme 1501: R1-R3 `remaining` bombardieri e caccia, valore della zona 101 = 0). Il valore delle
   coste nemiche entro 6 zone (3 turni di trasporto) toglie il secondo punto cieco con la scala di Hard (/10, dimezzato per zona).
   Scartato: una lista o quota di trasporti (ricetta, vietata) e cambiare le relazioni della partita vera (stato reale, rete).
2. **Il solo valore della zona anche nel primo turno di guerra** (`turni_di_guerra_con_valore_mare` 1): nella seconda prova
   (seme 1501) con il valore solo da neutrali Hard ha comprato scorta R1-R3 e a R4 il valore e' tornato 0 (stesso punto cieco della
   diagnosi): tutto in bombardieri. La vista di guerra resta solo nei round neutrali, come chiesto. Scartato: estendere oltre (il
   prompt dice neutralita').
3. **"Neutrale" = non ancora in guerra con TUTTI i futuri nemici** (la condizione della mappa
   `conditionAttachmentAmericansNotYetAtWarWithAll`): nella prima prova l'Italia ha dichiarato guerra agli USA a R2 e con
   "nessuna guerra" la vista spariva a R3 con i britannici ancora non alleati.
4. **Pesi 20** (B e C1): il peso piu' alto dei piani e quello del ponte di P3; sposta la scelta senza rendere vincibile un attacco
   perso. Scartato: 30-50 (un peso che domina la priorita' e' quasi un ordine).
5. **Soglie C2 80 / 55** (Hard 90 / 65): 10 punti sotto, solo con scambio stimato > 0 e solo vicino ai territori d'origine;
   prudenti perche' la Russia non deve svuotarsi. Scartato: 70 / 50 (la soglia minima 50 accetterebbe attacchi a moneta).
6. **Capitale regge = attacco realistico <= 40% tolte TUTTE le unita' della capitale che possono partecipare all'attacco**
   (stima prudente: Hard ne usa di solito meno). Impegno del nemico sulla capitale = 1 (`StimaUnica`, capitale).
7. **Riparazione: 1 PU per punto e costo minimo per unita' di terra** (fanteria 3): la regola della mappa; ogni fabbrica per conto
   suo (PU restanti dopo le riparazioni precedenti). Prima versione sbagliata (capacita' calcolata dalla capacita' gia' azzerata:
   a Mosca con danno 17 riparava 5 e restava a 0): corretta dopo la prova locale.

### Due leve (step P5)

Due leve indipendenti lato Alleati dello Stratega, default spenti (`p5.json`): autoplay `--stratega-acceso Allies=usa_proporzione`
(`norvegia_presto+norvegia_scorta`), pannello: caselle "USA in proporzione" e "Norvegia scortata" (la seconda accende anche
`norvegia_presto`). Nazioni, round della guerra, relazioni future e bersagli di B da `p4.json`. Con tutto spento lo Stratega
senza chiave = Hard (`NudoHardTest`, `IndicazioniP5Test.withTheSwitchesOffNothingActs`). Nessun nome nel codice (test sul
sorgente).
- **A `usa_proporzione`** (`ForzaSbarco`): fasi = round neutrali (`GuerraVicina.neutrale`), ultimo neutrale (round =
  `guerra_dopo_il_round`), primo turno di guerra (round + 1); dopo: niente. All'inizio dell'acquisto, sul tabellone vero e con il
  calcolatore: porto = fabbriche proprie che piazzano in mare; truppe in patria = unita' di terra trasportabili (non contraerea)
  nei territori d'origine propri uniti per terra a una fabbrica del porto; trasporti posseduti con i posti liberi.
  Passo 1: trasporti nuovi = first fit decreasing dei costi di trasporto delle truppe sui posti liberi e poi su trasporti nuovi
  (capacita' del trasporto piu' economico). Passo 2: zona d'arrivo = la zona di mare piu' vicina alle zone del porto (entro
  `raggio_zona_arrivo` 10) accanto a una costa nemica (nemici = in guerra o futuri nemici dei dati) o a una base alleata
  (alleata o futura alleata) con un vicino nemico per terra o per una zona di mare; a parita' la minaccia piu' bassa. Minaccia =
  massimo attacco nemico sulla zona (`populateEnemyAttackOptionsOfEveryEnemy`, solo unita' dei nemici); convoglio = flotta propria
  (navi da guerra e aerei in mare) + trasporti posseduti + trasporti del passo 1 + navi/aerei alleati nella zona; un'unita' alla
  volta tra navi da guerra e aerei da portaerei (solo con posti liberi sulle portaerei), quella che abbassa di piu' la vittoria
  nemica per PU (`Risposta.miglioreAcquisto`; se nessuna la abbassa: tutte le unita' di un tipo che i PU permettono), fino a
  `soglia_convoglio` 40 o PU finiti o `max_unita_scorta` 12. Passo 3: carico = riempimento di un trasporto con l'opzione di terra
  di efficienza anfibia di Hard (`getAmphibEfficiency`, senza il caso) piu' alta che entra; carichi = PU rimasti / (trasporto +
  carico), entro i posti di piazzamento delle fabbriche del porto. Ordini (`ProPurchaseOrders`, quota 100: la difesa di Hard
  solo dove una fabbrica o la capitale rischia): categorie `p5 1 trasporti`, `p5 2 scorta <tipo>`, `p5 3 carico <i> ...` in
  quest'ordine; piazzamento preferito: zona del porto piu' vicina all'arrivo, poi le fabbriche. I PU rimasti (meno di un carico)
  a Hard. Primo turno di guerra: in piu' il solo valore delle zone di mare di P4 (`GuerraVicina.soloValoreMare`, niente
  bombardieri). Ultimo turno neutrale, non combattimento prima di Hard: truppe nei territori di casa accanto alla zona di ogni
  trasporto proprio caricate (costo di trasporto decrescente), trasporti e carico trattenuti da Hard in quel turno.
- **B `norvegia_scorta`** (`ScortaSbarco`, con `norvegia_presto`): per i bersagli col peso di B del round, quando Hard scarterebbe
  lo sbarco per "transports_exposed" (`keepsLandingWithExposedTransports`, il contesto - zone di scarico, opzioni d'attacco nemiche
  di Hard, unita' che muovono - preso da `checksLandingTransports`): per ogni zona di scarico, difensori = unita' alleate non
  proprie della zona + trasporti e navi da bombardamento dello sbarco; candidati = navi da guerra proprie non usate nel
  combattimento che arrivano nella zona in questo turno per mare senza nemici (una portaerei con i suoi aerei); minaccia = il
  massimo attacco nemico di Hard sulla zona. Scorta minima (`scortaMinima`): nessuna se la zona regge (<= 40%); se nemmeno con
  tutti i candidati: sbarco annullato e nel registro quante navi del tipo piu' economico mancavano; altrimenti un candidato alla
  volta (vittoria nemica abbassata per TUV) e poi tolti quelli non necessari. Sbarco tenuto: le navi di scorta vanno nella zona
  nel non combattimento prima di Hard e restano li' (trattenute) quel turno. La riserva della capitale di Hard non cambia.
- **Registro**: `usa_proporzione` (PIANO_NEUTRALE / PIANO_PRIMO_TURNO: truppe in patria, trasporti posseduti e posti liberi,
  trasporti mancanti, zona d'arrivo, minaccia, vittoria nemica prima/dopo la scorta, convoglio regge, passi 1-3 con PU, PU a Hard,
  comprato davvero per passo da `ProPurchaseOrders.Result`, non comprati; CARICATE: truppe caricate per tipo, trasporti caricati),
  `norvegia_scorta` (SCORTA_TROVATA / SCORTA_MANCANTE: zone, minaccia, difensori, scorta disponibile e scelta, vittoria nemica
  prima/dopo/con tutta, mancante, preso, truppe sbarcate, scorta mossa e non mossa; PERDITE_SCORTA all'inizio del turno dopo).
- **Autoplay**: `MonitorP5` (`round[].p5`: acquisti USA del round in PU per terra/trasporti/navi/aerei, trasporti e navi da guerra
  USA, unita' di terra USA in patria - territori d'origine uniti per terra alla capitale - e a bordo, navi da guerra britanniche,
  perse del round: trasporti USA e navi da guerra britanniche scomparse tra due passi). Blocco `p5` (`ConfrontoP5.blocco`):
  `usa_acquisti_pu.{1..5}`, `usa_forza.{3,4}`, `round_primo_sbarco_usa_6`, `usa_sbarcate_cumulate.{5,6,8,10}.{totale,dove}`,
  `usa_trasporti_persi_r8`, `uk_navi_perse_r4`, `norway_alleata.{2,3,4,6}`, `reddito_tedesco.{4,6}`, `esercito_tuv.{6,8,10}`,
  `cadute`, `mosca_oltre_r14`, `regno_unito_perso`, `registro`. Sezione "P5" di `riepilogo-generale.md`.
- Test: `IndicazioniP5Test`, `ConfrontoP5Test`.

### Scelte di P5 (fatte da solo, con il perche' e l'alternativa scartata)

1. **A senza la vista di guerra di P4, ma con la quota d'ordine piena e nessuna difesa "critica" nei round neutrali**: le
   prove locali (seme 1541) mostrano che con gli ordini Hard comprava ancora 13-21 PU di fanteria/artiglieria per la "difesa"
   contro i britannici (da neutrale ogni non alleato e' un nemico, diagnosi di P4) per due vie: (a) il tetto della strategia
   dello Stratega (`--tetto-strategia 70`) lascia a Hard la sua difesa e il 30% dei PU; (b) la capitale "a rischio". Correzioni:
   `strategyCapPercent` vuoto con gli ordini di A (come gia' per impegno e compiti) e `capitalGuardThreshold` 100 nei round
   neutrali (come la squadra di Gibilterra di R6); nel primo turno di guerra la soglia di Hard. Scartato: riusare la vista di
   guerra (il prompt chiede di riusare da usa_pronti solo la parte anti-bombardieri; la uso: `soloValoreMare` nel primo turno di
   guerra).
2. **Sottomarini fuori dalla scorta** (A e B, anche tra i difensori contati): con l'aviazione nemica la vittoria nemica crolla con
   pochi sottomarini (prova B, seme 1542: 3 sottomarini 100% → 15%) perche' gli aerei non li colpiscono senza cacciatorpediniere,
   ma i colpi vanno ai trasporti: la regola "vittoria <= 40%" li darebbe protetti mentre affondano. Regola generica: esclusi i tipi
   che possono evadere o che qualche attaccante non puo' colpire. Scartato: cambiare la misura (prompt: soglia esistente 40%).
3. **Zona d'arrivo = la piu' vicina, a parita' la minaccia piu' bassa**; zone d'arrivo trattate come "nostre" nel calcolo della
   minaccia (`clearedTerritories`), altrimenti una zona vuota non risulta attaccabile (prima versione: minaccia 0 a 105 SZ con la
   Luftwaffe accanto). La zona cambia tra i turni (seme 1541: 105 SZ a R1, poi 91 SZ): ricalcolo ogni turno come chiesto.
4. **Carico = efficienza anfibia di Hard senza il caso** (`getAmphibEfficiency`, la stessa misura che Hard usa per riempire i
   trasporti, senza `randomizePurchaseOption`): esce 2 fanterie per trasporto; Hard poi sostituisce fanterie con artiglierie col suo
   passo `upgrade` (comprato davvero: 1 artiglieria + 1 fanteria). Scartato: un mix fisso fanteria+artiglieria (quantita' scritta a
   mano).
5. **Truppe in patria = territori d'origine propri uniti per terra a una fabbrica del porto**, senza contraerea: in Europe 1940 gli
   USA hanno anche territori d'origine in Cina, da non contare. Il monitor usa lo stesso criterio dalla capitale.
6. **B: scorta mossa nel non combattimento, prima di Hard**, non nel combattimento: le navi che non combattono hanno ancora tutto il
   movimento e una mossa in zona senza nemici e' sempre permessa; la decisione si prende durante la pianificazione di Hard (anche
   sulla copia all'acquisto), le unita' sono ritrovate per id. Candidati = navi non usate nel piano d'attacco a quel punto.
   "Mancante" nel registro = navi del tipo con la miglior difesa per PU aggiunte finche' regge (max 10).
7. **Passo 2 anche quando la scorta non basta** (nessuna regola nel prompt): si compra un'unita' alla volta finche' ci sono PU o
   nessuna abbassa la vittoria; se la scorta non arriva al 40% il registro lo dice (`convoglio_regge` false). Scartato: saltare la
   scorta se irraggiungibile (sarebbe una regola nuova).

### Due leve (step P6)

Due leve indipendenti lato Alleati dello Stratega, default spenti (`p6.json`): autoplay `--stratega-acceso
Allies=usa_proporzione+sbarco_concentrato` (`norvegia_presto+norvegia_esposta`), pannello: caselle "Sbarco USA concentrato" e
"Norvegia anche esposta" (la seconda accende anche `norvegia_presto`). Con tutto spento lo Stratega senza chiave = Hard
(`NudoHardTest`, `IndicazioniP6Test.withTheSwitchesOffNothingActs`). Nessun nome nel codice (test sul sorgente).
- **A `sbarco_concentrato`** (`SbarcoConcentrato`, nazioni dei dati: Americans, tutta la partita), nel combattimento prima di Hard:
  - **Forza** = trasporti propri CARICHI (solo truppe proprie a bordo) + **forza alle basi** (estensione decisa con Matteo dopo la
    prima prova locale, scelta 1): truppe proprie trasportabili in una base amica (terra propria o alleata, non una capitale propria,
    nessun confine di terra con un bersaglio valido) con trasporti propri vuoti e non ancora mossi in una zona accanto senza nemici;
    carico pianificato (costo di trasporto decrescente, poi attacco), caricato e sbarcato nello stesso combattimento.
  - **Bersagli validi** (`bersaglioValido`): terra di un nemico in guerra della ALTRA alleanza configurabile (mai i neutrali, nemmeno
    in guerra come Neutral_Axis; mai basi amiche). Raggiungibili = zona di scarico senza nemici accanto al bersaglio, rotta senza
    nemici entro il movimento (`getRouteForUnits`, canali compresi).
  - **SBARCO_IN_FORZA**: per ogni bersaglio il carico di tutti i trasporti che ci arrivano contro i difensori (calcolatore di Hard);
    tra quelli con vittoria >= `soglia_vittoria` 70 il valore piu' alto (`valore`: 3 x produzione con obiettivi nazionali x (1 +
    fabbrica nemica) + 3 x VC x 5 + 3 x produzione x 3 se capitale), a parita' la vittoria; tutto il carico sbarca li'; ripetuto per i
    trasporti rimasti.
  - **ATTESA** / **AVVICINAMENTO**: nessun bersaglio vinto ⇒ i trasporti in portata aspettano (`attese`: trasporto, o "base:<nome>"
    per la forza alle basi), quelli fuori portata si avvicinano; nel non combattimento (prima di Hard) i trasporti carichi rimasti si
    radunano in UNA zona (`raduno`: posizioni d'attacco = zone senza nemici da cui una zona di scarico di un bersaglio e' entro il
    movimento; prima quelle che piu' trasporti raggiungono ora, poi la distanza totale, poi il valore del bersaglio vicino; delle
    prime `zone_raduno_valutate` 5 la prima che regge con tutta la scorta <= `soglia_scorta` 40, altrimenti la meno esposta), con la
    scorta minima che basta o, se non basta, tutta quella che arriva; le truppe alla base restano li' (fuori dalle mosse di Hard).
  - **SBARCO_DOPO_ATTESA**: dopo `round_di_attesa` 1 round lo scambio migliore (`Stima.scambio` = vittoria x valore + TUV swing -
    rischio dei trasporti; rischio = vittoria nemica nella zona di scarico con trasporti + tutta la scorta che arriva x TUV dei
    trasporti), anche negativo per i trasporti carichi; per la forza ancora alla base con scambio negativo: truppe a Hard (scelta 2).
  - **Dopo lo sbarco**: scorta minima ai trasporti vuoti nella zona di scarico solo se basta (scelta 3), poi i trasporti sono di Hard;
    acquisti: di Hard (con `usa_proporzione` quelli di P5 nei round neutrali e nel primo di guerra).
- **B `norvegia_esposta`** (con `norvegia_presto`): per i bersagli di `p6.json` (British: Norway) peso d'attacco 20 nei round 1-8 se
  di un nemico in guerra (`IndicazioniP6.pesoAttacco`, nel massimo dei pesi di `attackPriorityPlanBonus`), peso di tenuta 20 fino al
  round 10 se proprio o alleato (`pesoTenuta` in `defensePriorityBonus`). Quando Hard scarterebbe lo sbarco per "transports_exposed"
  (`keepsLandingWithExposedTransports`, contesto da `checksLandingTransports`), `ScortaSbarco.decidiEsposta` lo tiene SEMPRE
  (`KEPT_ESPOSTA`): scorta minima che basta (<= 40) tra le navi che arrivano escluse quelle nelle zone di mare accanto alle capitali
  proprie (`zoneCapitale`, `candidatiFuoriCasa`); se nemmeno tutte bastano, nessuna scorta (scelta 4). La scorta si muove nel non
  combattimento prima di Hard (come P5). `norvegia_scorta` resta nel codice, spento.
- **Registro**: `sbarco_concentrato` (SBARCO_IN_FORZA, ATTESA, AVVICINAMENTO, SBARCO_DOPO_ATTESA con carico a bordo e alle basi,
  bersagli con vittoria/valore/scambio, bersaglio e perche', unita' sbarcate, zone di scarico, `oltre_un_round`; ESITO_SBARCO preso,
  superstiti, scorta e minaccia nelle zone; RADUNO zona, arrivati/in viaggio, scorta; SEGUITO_SBARCO al turno dopo: trasporti persi,
  territorio ancora alleato), `norvegia_esposta` (SBARCO_ESPOSTO zone, minaccia, scorta, sbarcate, preso; ESITO_ESPOSTO tenuto ma
  non eseguito da Hard; PERDITE_ESPOSTO trasporti e navi persi nel turno nemico dopo).
- **Autoplay**: `MonitorP6` (`round[].p6`: unita' di terra tedesche in tutto e in Europa occidentale - France, Normandy Bordeaux,
  Holland Belgium, Western Germany, Southern France, Northern Italy, Southern Italy -, unita' USA a bordo da 3+ fine round, trasporti
  britannici persi del round). Blocco `p6` (`ConfrontoP6.blocco`): `sbarchi_usa_per_round` e `sbarchi_usa_taglie_r8` (1-2, 3-5, 6-9,
  10+; uno sbarco = un territorio in un round), `sbarchi_usa_6_entro_r8`, `round_primo_sbarco_usa_6`, `usa_sbarcate_cumulate.{5,6,8,
  10}.{totale,dove}`, `usa_trasporti_persi_r8`/`_totale`, `uk_perse_r4.{trasporti,navi_da_guerra}`, `usa_a_bordo_3_round_max`,
  `tedeschi.{6,8,10}.{totale,ovest}`, `esercito_tuv.{6,8,10}`, `norway_alleata.{2,3,4,6,8}`, `norway_sbarchi_uk`,
  `reddito_tedesco.{4,6,8}`, `cadute`, `mosca_oltre_r14`, `regno_unito_perso`, `registro` (sc_* e es_*). Sezione "P6".
- Test: `IndicazioniP6Test` (14), `ConfrontoP6Test` (2).

### Scelte di P6 (fatte da solo o concordate, con il perche' e l'alternativa scartata)

1. **Forza alle basi (concordata con Matteo durante lo step)**: nella prima prova locale (seme 1581, 8 round) i trasporti USA erano
   carichi a inizio turno solo a R4 (l'ondata caricata da `usa_proporzione`): Hard porta le truppe USA alle basi nel non
   combattimento scaricandole nello stesso turno e poi le sbarca a gocce caricandole dalla base nel combattimento; a fine round non
   ci sono mai truppe a bordo. Alla lettera la leva agiva quasi solo sulla prima ondata. Scelta: la forza alla base conta come
   caricata (stesse regole). Scartate: la lettura letterale (effetto quasi nullo) e un aggancio nuovo in ProAi per vietare a Hard lo
   scarico in base (invasivo).
2. **Forza alla base con scambio negativo dopo l'attesa = truppe a Hard** (non uno sbarco suicida): per i trasporti carichi la
   regola del prompt resta letterale (sbarcano comunque, le truppe non possono restare a bordo); per le truppe a terra in una base lo
   sbarco a perdita non serve alla regola "non restare a bordo". Scartato: sbarco comunque anche dalla base.
3. **Scorta dei trasporti vuoti dopo lo sbarco solo se basta**: i trasporti scarichi non possono piu' muoversi nel turno; mandare
   navi in una zona che non regge aggiunge perdite. Nel raduno a bordo (truppe sui trasporti) invece tutta la scorta che arriva se la
   minima non basta.
4. **B senza scorta quando nemmeno tutta basta** e mai dalle acque della capitale: si rischiano i trasporti (accettato dal prompt),
   non la flotta di casa.
5. **Neutrali esclusi con la regola delle alleanze configurabili**: nella seconda prova locale gli USA sbarcavano in Cile (Neutral_Axis
   in guerra con loro): la sola "guerra" non basta. Scartato: elenco di territori (vietato).
6. **Valore = scala di Hard**: 3 x produzione x (1 + fabbrica) + 3 x VC x 5 (valore VC di Hard Beta) + 3 x produzione x 3 per la
   capitale (Hard: produzione x (1 + 3 x capitale)).
7. **Raduno in una sola zona** per tutta la forza a bordo, scelta per numero di trasporti che ci arrivano ora; chi non arriva si
   avvicina lungo la rotta. Scartato: un raduno per gruppo (la forza si disperde, contro il prompt).

### Tre leve (step P7)

Tre interruttori indipendenti lato Alleati dello Stratega, default spenti (`p7.json`): autoplay `--stratega-acceso
Allies=...+niente_neutrali+ponte_uk+ponte_pronti`, pannello: caselle "Niente neutrali", "Ponte del Regno Unito", "Truppe
britanniche pronte". Tutti spenti = decisioni identiche a P6 (agganci nuovi con default = Hard; `IndicazioniP7Test`,
`NudoHardTest`). Nessun nome nel codice (test sul sorgente). `compiti` resta spento e intoccato.
- **A `niente_neutrali`** (USA, Regno Unito, Francia, Russia): `ProPlusTuning.allowsPoliticalAction` toglie ogni azione politica
  che porta a guerra con `Neutral_True` (anche dalle azioni "altre"); `excludesAttackTarget` toglie dai bersagli d'attacco ogni
  territorio di terra il cui proprietario e' `Neutral_True`. Gli ex neutrali dell'Asse restano bersagli. Registro
  GUERRA_NEUTRALI_ESCLUSA, BERSAGLIO_NEUTRALE_ESCLUSO (solo sul gioco reale, mai sulle copie della simulazione).
- **B `ponte_uk`** (Regno Unito, nel suo turno; gli USA giocano prima nello stesso round): T = territori con almeno 6 unita' USA
  sbarcate in questo round dal registro di `sbarco_concentrato` (SBARCO_IN_FORZA, SBARCO_DOPO_ATTESA, sommati per territorio).
  - T dell'Asse: **peso 40** (`peso_attacco`) nella priorita' degli attacchi di Hard (massimo con i pesi di P4/P6); soglie e
    controllo dei trasporti esposti di Hard invariati (Hard conta gia' le navi alleate nella zona di scarico). Gli sbarchi del
    round si leggono a inizio acquisto sul gioco reale (`IndicazioniP7.inizioTurno`, stato `ProPlusTuning.p7b`): Hard pianifica
    il combattimento su una copia della partita, dove il registro (in memoria per oggetto partita) e' vuoto.
  - T alleato: nel non combattimento, DOPO il combattimento di Hard e prima del suo non combattimento, i trasporti britannici
    che arrivano in una zona accanto a T (rotta senza nemici entro il movimento) portano in T le truppe britanniche gia' a bordo o
    caricabili lungo la rotta (partenza -> zona di carico -> zona di scarico entro il movimento; truppe delle terre accanto alla
    zona di carico, scelte da `ProTransportUtils.getUnitsToTransportFromTerritories`); zona di scarico: la meno minacciata (TUV
    nemico in portata - copertura alleata) tra quelle raggiungibili; se una zona risulta esposta i suoi trasporti provano le
    altre zone accanto a T (fino a 3 passate); dalla
    capitale e dalle fabbriche esce un'unita' solo finche' l'attacco realistico nemico vi vince al massimo 100 - win% di Hard.
    Controllo dei trasporti esposti come Hard: escluso se 0,75 x TUV che il nemico distrugge nella zona (contro trasporti + navi
    alleate presenti, USA comprese) > TUV sbarcato + produzione di T x (1 + 3 x capitale). Registro PONTE_RINFORZO,
    PONTE_ESPOSTO, PONTE_NON_RAGGIUNGIBILE, PONTE_PESO_ATTACCO, PONTE_ESITO.
- **C `ponte_pronti`** (acquisti del Regno Unito, con gli USA in guerra con l'altra alleanza): ordine d'acquisto senza obbligati,
  mix "40% dei PU rimasti dopo la difesa di Hard" (categoria unica, tipi = il carico di un trasporto per efficienza anfibia di
  Hard), piazzamento preferito United Kingdom, `minimumShare` 0 e nessun tetto della strategia; solo finche' i posti di trasporto
  delle truppe di terra in patria non superano la capacita' dei trasporti britannici nelle zone accanto. Registro
  PRONTI_INDICAZIONE, PRONTI_OLTRE_CAPACITA.
- **Diagnostica** (sola lettura, tutte le configurazioni): `MonitorP7` registra ogni arrivo via mare di truppe USA e britanniche
  (unita' che a inizio passo di movimento era in mare, o arriva dove non poteva arrivare via terra) per round, nazione, territorio,
  con proprietario a inizio turno, presa, zone di scarico, navi alleate, trasporti USA persi prima del turno USA dopo, alleato a fine
  round dopo; per gli sbarchi USA >= 6 la raggiungibilita' britannica a inizio turno britannico; attacchi alleati ai neutrali; ex
  neutrali dell'Asse; neutrali catturati; il Regno Unito per round. `ConfrontoP7` ne fa il blocco `p7` e le tabelle F1-F4.

### Scelte di P7 (fatte da solo, con il perche' e l'alternativa scartata)

1. **B con T alleato = rinforzo eseguito dalla leva, non un peso nella difesa di Hard**: il non combattimento di Hard toglie dalla
   difesa i territori che non puo' tenere, senza fabbrica o "gia' tenuti" (`prioritizeDefendOptions`), quindi un peso li' non
   avrebbe portato il rinforzo "nella maggior parte dei casi" come chiede il prompt. La leva muove dopo gli attacchi di Hard (nulla
   cancellato), non trattiene unita' e non aspetta; Hard ha tutto il resto. Scartati: peso in `defensePriorityBonus` (inerte nei
   casi tipici), lista "da tenere" (`defenseLists`, cambia la difesa di tutto il resto).
2. **Peso d'attacco 40** con T dell'Asse: il doppio del peso di Norway (20), che Hard vedeva senza sceglierlo.
3. **Carico lungo la rotta e zona meno minacciata** (dopo il giro 2 della prova breve: su 37 casi del registro, 13 "non
   raggiungibile" con trasporti che arrivavano ma senza truppe accanto alla zona di partenza, 14 "esposti" con un'altra zona
   accanto a T piu' sicura). Il controllo dell'esposizione resta quello di Hard, applicato a ogni zona usata.
4. **Registro solo sul gioco reale**: una riga scritta su una copia della simulazione apriva una cartella di diario nuova (visto
   nella prima prova locale: 5 cartelle in piu' in una partita; `prune` poteva togliere la cartella vera).
5. **CI in gruppi di 5 partite per job** (216 job): non ho potuto leggere la documentazione dei limiti (host bloccato dalla
   sandbox) e "256 job per workflow run" puo' voler dire per matrice o per run; con 216 job va bene in entrambi i casi.
6. **Peso letto a inizio turno** (giro 2: 0 righe PONTE_PESO_ATTACCO su 7 sbarchi USA falliti): il combattimento di Hard e'
   pianificato sulla copia della simulazione d'acquisto, dove il registro e' vuoto.
7. **Teste di ponte e F3 solo su territorio nemico**: il monitor vede anche i trasferimenti USA verso le basi (Gibilterra, Central
   America), che nel giro 2 erano un terzo degli "sbarchi >= 6"; restano nella tabella F1 con proprietario "alleato".
8. **Attacchi ai neutrali solo in guerra con loro**: truppe britanniche entrate in un neutrale divenuto amico (dopo la guerra
   dell'Asse ai neutrali) non sono un attacco.
9. **F3 "raggiungibile"** = trasporti britannici che arrivano in una zona accanto a T entro il loro movimento passando per zone
   senza navi nemiche; "caricabili" = truppe nelle terre accanto alle zone da cui il trasporto parte o passa, riempiendo i posti
   per costo di trasporto crescente (approssimazione di sola lettura, i canali non sono controllati).

### Ponte concentrato (step P9+P10)

Interruttore alleato `ponte_concentrato` (default spento, `p9.json`; autoplay `--stratega-acceso Allies=...+ponte_concentrato`;
pannello: casella "Ponte concentrato"). Solo Regno Unito, nel suo non combattimento, dopo gli attacchi di Hard e prima del suo non
combattimento (`ProPlusAi.playLevers`). **Sostituisce `ponte_uk`** quando acceso (`IndicazioniP7.attivo(PONTE_UK)` e' falso: niente
rinforzo di P7 e niente peso d'attacco). Spento = decisioni identiche a 187040c (`PonteConcentratoTest`, `NudoHardTest`).
- Candidati: territori con >= 6 unita' USA sbarcate nel round (registro di `sbarco_concentrato`, come `ponte_uk`), ora alleati,
  raggiungibili da trasporti britannici con truppe caricabili: stesse rotte, stessa guardia di capitale e fabbriche (Hard: un'unita'
  esce solo finche' il nemico vi vince al massimo 100 - win%) e stesso controllo dei trasporti esposti di `PonteRegnoUnito` (navi
  alleate nella zona contano come difesa; tre passate su altre zone). Metodi di `PonteRegnoUnito` resi visibili nel pacchetto, logica
  invariata.
- Per candidato: vittoria del **miglior contrattacco** (stima "tenibile" di Hard: `getEnemyAttackOptions().getMax(T)`, unita' massime
  di UN nemico tra `nazioni_contrattacco` = Germania/Italia, anfibie e bombardamento compresi) contro difensori alleati di terra/aria
  ora, PRIMA e DOPO aver aggiunto tutto il carico che puo' arrivare.
- Bersaglio: uno solo, vittoria DOPO < 65% (`soglia_attacco_pct`) e PRIMA >= 65%, calo maggiore (pari: nome); tutto il carico ci va.
  Nessun bersaglio: nulla. Registro (tipo `ponte_concentrato`, una riga per turno britannico): PONTE_CONC_RINFORZO (bersaglio,
  prima/dopo, unita' mandate / che potevano arrivare), PONTE_CONC_NESSUN_CANDIDATO, PONTE_CONC_NESSUNO_SOTTO_SOGLIA,
  PONTE_CONC_GIA_SICURO, PONTE_CONC_ESPOSTI, PONTE_CONC_RIFIUTATO; `candidati` con i numeri di ciascuno.
- Diagnostica (autoplay, tutte le configurazioni): `MonitorP7` segue le teste di ponte USA (>= 6, territorio dell'Asse, prese) dalla
  fine del turno britannico alla fine del round dopo: difensori, Asse in portata (approssimazione: terra entro il movimento via terra,
  aerei entro il movimento, niente anfibi), contrattacchi (chi, prima o dopo il turno USA successivo, attaccanti/difensori, perdite,
  esito). `ConfrontoP9`: blocco `p9` e sezione "P9+P10". "USA sbarcate" (anche nel blocco `p7.usa_sbarcate.N.totale`) = solo
  sbarchi su territorio non alleato a inizio turno USA: prima contava anche i trasferimenti verso basi alleate (French West Africa,
  Gibraltar, ...), da qui i valori 4 volte piu' alti di P7.

### Scelte di P9+P10 (fatte da solo, con il perche' e l'alternativa scartata)

1. **"Miglior contrattacco" = il massimo di UN nemico come Hard** (`getMax`), non la somma Germania + Italia: i due giocano in turni
   diversi e il prompt chiede la stima di Hard. Scartata: unione delle unita' dei due (sovrastima).
2. **Guardia di capitale e fabbriche tenuta**: "tutto il carico che puo' arrivare" e' contato dopo la guardia (che e' la difesa di
   Hard, non una riserva della leva) e dopo il controllo dei trasporti esposti; il registro riporta anche le unita' caricabili prima
   della guardia.
3. **Con entrambi accesi vale `ponte_concentrato` anche per il peso d'attacco**: `ponte_uk` e' spento del tutto.
4. **Contrattacchi seguiti fino alla fine del round dopo**, con il flag "prima del turno USA": dopo il turno USA del round dopo la
   testa di ponte puo' essere stata svuotata dagli USA stessi (visto nella prova locale: Spain 20 difensori a fine turno UK, 2 al
   contrattacco italiano del round dopo).

### Pannello a due caselle (step P11)

Il pannello "Stratega (LLM)" ha **due sole caselle di strategia** (default spente; valgono per le nazioni "Pro+ Stratega LLM (Europe
1940)" e per le partite nuove):
- **"Alleati consigliati"** = `usa_proporzione` + `sbarco_concentrato` + `niente_neutrali` accesi, tutti gli altri interruttori
  alleati spenti (`impegno` compreso: nel profilo accendeva l'impegno di entrambe le alleanze). Spenta = Alleati Hard.
- **"Asse consigliato (assedio di Mosca)"** = `assedio` nel profilo (che accende `impegno` + `assedio` per l'Asse), `italia_convoglio`
  spento. Spenta = Asse Hard.
- Le caselle singole (Impegno, Assedio, Italia in convoglio, Squadra di Gibilterra, Compiti, Regno Unito P3, USA pronti, Norvegia *,
  Fronte russo, USA in proporzione, Sbarco concentrato, Niente neutrali, Ponte UK, Truppe pronte, Ponte concentrato) sono sparite dal
  pannello; gli interruttori restano in `StrategaInterruttori`, nel profilo (`ProfiloStratega.setX`) e nell'autoplay
  (`--stratega-acceso`) come prima. `Stratega.registra` invariato.
- `ProfiloStratega`: `alleatiConsigliati()`/`setAlleatiConsigliati`, `asseConsigliato()`/`setAsseConsigliato`, `normalizza()`.
  `salva()` scrive `pannello=p11`; un file **senza** questa chiave (profilo vecchio, una casella per interruttore) viene normalizzato al
  caricamento (`carica()`, quindi anche nel gioco senza aprire il pannello): ogni parte resta accesa solo se e' esattamente la sua
  combinazione consigliata, altrimenti i suoi interruttori vanno a spento. Profili salvati da P11 in poi (test, autoplay) non vengono
  toccati. Test: `PannelloConsigliatiTest` (game-core, 7), `StrategistPanelTest` (+3).

### Scelte di P11 (fatte da solo, con il perche' e l'alternativa scartata)

1. **Migrazione con marcatore nel file** invece di normalizzare in `Stratega.registra`: i test di P1-P10 accendono interruttori singoli
   nel profilo e si aspettano che `registra` li applichi ("restano utilizzabili dai test come oggi"). Senza migrazione al caricamento un
   profilo vecchio con, per esempio, `compiti` avrebbe continuato a giocarlo con la casella mostrata spenta.
2. **`impegno` del profilo conta come interruttore alleato**: accende l'impegno anche degli Alleati; un profilo vecchio impegno + assedio
   diventa "Asse consigliato" acceso e Alleati spenti (Hard).
3. **Asse consigliato = `assedio` senza `italia_convoglio`**: `assedio` nel profilo accende gia' `impegno` per l'Asse.

### Leve dell'Italia e Alleati finali (step P12)

**Alleati consigliati = "Alleati finali"** (`ProfiloStratega.alleatiConsigliati`/`setAlleatiConsigliati`): `usa_proporzione`,
`sbarco_concentrato`, `niente_neutrali`, `norvegia_presto`, `norvegia_esposta`, `ponte_concentrato` accesi, gli altri alleati spenti.
Il nucleo di P11 (i primi tre, gli altri tre spenti) conta come casella accesa e `normalizza()` lo porta a sei. Marcatore del profilo
`pannello=p12`: un profilo senza marcatore o con `p11` viene normalizzato al caricamento. Logica degli interruttori invariata.

**Quattro leve dell'Italia** (`ai/proplus/LeveItalia`, dati `proplus/strategia/p12.json`, default spenti, sopra impegno + assedio;
autoplay `--stratega-acceso Axis=impegno+assedio+italia_est+...`; NON nel pannello, casella dell'Asse invariata). Tutte spente = nessun
codice nuovo agisce (`LeveItaliaTest.allOffNothingActs`, `NudoHardTest`). Nessun nome nel codice (test sul sorgente).
- **B `italia_est`** (non combattimento italiano, dopo l'impegno e dopo D/C/E, prima di Hard): le unita' di terra italiane con movimento,
  fuori dall'Africa (`italia_livello1` + `italia_livello2` di R4), non trattenute dalle altre leve (senza D: mai quelle in Southern Italy)
  si muovono via terra alleata verso il territorio dell'Asse del `fronte_sud` (Romania, Bessarabia, Ucraina, ... Russia) con unita'
  tedesche piu' vicino per terra all'obiettivo corrente dell'assedio (impegno tedesco, riserva: Mosca); nessuno con tedeschi: il piu'
  vicino del fronte. Trattenute li' (Hard non le sposta nel turno).
- **D `capitale_minima`**: guarnigione = minimo di unita' di terra (candidate: le italiane gia' in capitale, poi quelle che arrivano per
  terra, per difesa decrescente, poi fanterie ipotetiche) che porta la vittoria del miglior attacco nemico (stima di Hard
  `getEnemyAttackOptions().getMax`, anfibi e bombardamento) sotto il 30% (`LeveItalia.guarnigione`, ricerca esponenziale + binaria).
  Nessuna minaccia = zero. Acquisto: le mancanti come fanterie obbligate in capitale (con le sole leve senza mare aggiunte agli ordini
  dell'impegno). Non combattimento: tiene il minimo e porta le vicine. Mancanti salvate (`Pro+ stratega p12: Axis`): nel turno tedesco
  le unita' tedesche gia' in capitale restano e quelle in Italia accanto ci vanno (`LeveItalia.tedeschi`).
- **C `italia_africa`, E `italia_gibilterra`** = UN compito di mare per turno (`compitoMare`): Egitto non dell'Asse (C) -> Gibilterra
  non dell'Asse (E) -> il piu' minacciato dei due presi. Scarico: Egitto/Gibilterra se dell'Asse, per l'Egitto altrimenti il territorio
  dell'Asse del Nord Africa piu' vicino per terra all'Egitto; altrimenti il convoglio va carico accanto al bersaglio. Ogni trasporto
  italiano vuoto va al porto (`porti`) che ha truppe da caricare, carica, naviga e scarica nello stesso turno; si rinuncia solo se nella
  sosta (senza scaricare) il convoglio verrebbe distrutto (vittoria nemica >= 95%). Gibilterra presa: si porta solo il minimo mancante
  (regola di D). La flotta italiana va nella zona dove sono finiti i trasporti e resta (Gibilterra presa: zona 92 finche' la vittoria
  nemica contro la flotta e' <= 40, altrimenti al porto). Combattimento, prima di Hard: trasporti carichi che raggiungono una zona libera
  accanto al bersaglio nemico sbarcano se la vittoria (calcolatore, solo carico) >= soglia minima di Hard del bersaglio; peso 40 al
  bersaglio del compito nella priorita' degli attacchi di Hard. Con C o E accesi la spola italiana dell'impegno e' spenta.
- **Bilancio unico** (ordini `ProPurchaseOrders` calcolati a inizio acquisto sul gioco reale, `LeveItalia.ordini`): difesa urgente di
  Hard intoccata; obbligati: fanterie di D in capitale, un trasporto se l'Italia ne ha meno di 2 (al porto piu' vicino al compito);
  mix: navi da guerra (destroyer/cruiser) = PU necessari perche' la flotta + trasporti reggano (<= 40%) nella zona del compito, al
  massimo 30% della base; Hard non compra altre navi (`ProTuning.buysOwnSeaUnits`, default true; `ProPurchaseAi` salta difesa navale e
  passo navale); il resto e' l'acquisto di terra di Hard. Con una leva di mare gli ordini P12 sostituiscono quelli dell'impegno anche se
  vuoti.
- **Registro**: `p12_bilancio` (P12_BILANCIO: compito, PU inizio/spesi, difesa Roma, trasporti, navi, terra, avanzati, tetto,
  `mare_entro_tetto`, guarnigione richiesta/mancante, vittoria contro la flotta, quota navi), `p12_turno` (P12_TURNO: roma, mare, est
  con i numeri), `p12_assalto` (P12_ASSALTO / P12_ASSALTO_NO), `p12_germania` (P12_GERMANIA_ROMA).
- **Autoplay**: `MonitorP12` (`round[].p12`: italiani di terra per regione italia / nord_africa / balcani_mo / sud_russia (Bessarabia,
  Ucraina e oltre) / gibilterra / altrove / in mare, trasporti vivi e persi, navi, reddito, Egitto e Gibilterra dell'Asse, i sei del Nord
  Africa, tedeschi a ovest e in Italia). Blocco `p12` (`ConfrontoP12.blocco`, codice H/F + 4 cifre, a3, h3, h5; cadute, Mosca R12, Roma
  R16, per round, registro, portate in Africa/Gibilterra entro R8, USA nel Mediterraneo entro R8, dati alleati). Sezione "P12": tabella per
  configurazione, 16 combinazioni H/F/sommate con classifica, effetto di ogni leva (Fisher, tutte/H/F), regressione logistica (IRLS,
  Wald) con avversario, leve e 6 coppie, tabelle 2x2, bilancio e misure per combinazione, Italia per round, round di caduta, Alleati con i
  tre confronti. Oltre 1200 partite `RiepilogoGenerale` non tiene in memoria registro, stratega_llm, p7_eventi, battaglie_top.
- **CI**: `[prova12]` (H1000, H0100, H0010, H0001, H1111, H0000 x semi 2101-2105, 30 job); `[completa]` P12 in tre blocchi di job
  (`play`, `play2`, `play3`, 5 partite per job; blocco 1 = 16 combinazioni contro H, 2 = contro F, semi 2101-2160; 3 = H0000 e F0000 su
  2161-2220 + a3, h3, h5 su 2101-2220), riepilogo parziale (`publish1`, `publish2`) dopo i blocchi 1 e 2, finale dopo il 3.
- Test: `LeveItaliaTest` (7), `PannelloConsigliatiTest` (+2), `StrategistPanelTest` (+1), `ConfrontoP12Test` (3).

### Scelte di P12 (fatte da solo, con il perche' e l'alternativa scartata)

1. **Le leve muovono, Hard decide il resto**: B, C, D, E sono mosse eseguite prima del non combattimento di Hard (unita' poi trattenute),
   non pesi: un peso nella difesa di Hard non porta truppe (lezione di P7). Unica eccezione il peso 40 sul bersaglio del compito di mare.
2. **B senza D non tocca la capitale**: il testo cita Balcani, Nord Italia e unita' appena piazzate; senza D nessuna regola dice quante
   unita' lasciare a Roma, quindi quelle in Southern Italy restano a Hard. Con D accese le eccedenti al minimo sono libere.
3. **B verso il fronte meridionale**: prima versione "Asse con tedeschi piu' vicino all'obiettivo" mandava gli italiani in Finlandia /
   Arcangelo quando l'obiettivo era Leningrado; il testo chiede il fronte russo meridionale. Lista `fronte_sud` nei dati.
4. **D all'acquisto = fanterie obbligate in capitale** (le mancanti); la difesa d'acquisto di Hard resta (punto 1 del bilancio): non si
   sostituisce la difesa di Roma di Hard col minimo di D, si aggiunge. Scartato: toccare la soglia di difesa della capitale di Hard.
5. **Hard non compra navi con C/E accese**: senza, nella prima prova Hard (via gli ordini dell'impegno, "flotta" con il Nord Africa
   dell'Asse) comprava 16 PU di cacciatorpediniere oltre il tetto. Il tetto "mai piu' del 30% + un trasporto" vale quindi anche per la
   difesa navale di Hard.
6. **Tedesco a Gibilterra non implementato**: da Francia del Sud o Italia Gibilterra si raggiunge solo dalla Spagna (neutrale) o per mare
   con trasporti tedeschi: la regola non ha mosse possibili.
7. **Sbarco su Egitto/Gibilterra solo con trasporti gia' carichi** accanto al bersaglio (caricati nel non combattimento prima) e solo col
   carico italiano nel calcolo (niente bombardamento): conservativo, Hard puo' unirsi con aerei e terra grazie al peso.
8. **"Regge" = vittoria nemica <= 40%** (soglia della scorta di P5/P6), "distrutto" = >= 95%: valori scelti, nei dati.

### Tre leve in disegno fattoriale (step P13)

Tre interruttori indipendenti, default spenti (`p13.json`), NON nel pannello (le caselle restano quelle di P12). Tutti spenti =
decisioni identiche a 8a05793 (ogni aggancio e' dietro `attivo`, `LeveP13Test.allOffNothingActs`, `NudoHardTest`). Nessun nome di
nazione, territorio o tipo di unita' nel codice (test sul sorgente). Le leve dell'Italia di P12 non sono toccate.
- **A `taranto`** (Alleati; solo Regno Unito, solo al round 1, nel combattimento PRIMA di Hard, `ProPlusAi.playTaranto`): forze
  candidate contro la zona 97 = navi britanniche della zona 98 (portaerei, incrociatore, cacciatorpediniere) che la raggiungono, il
  tattico (atterra a Malta), il caccia di Malta (rientra a Malta), il bombardiere di Londra (atterra a Malta; rotta nel combattimento
  reale, quindi col bonus dell'aeroporto: movimento 7, rotta 5), fino a 2 caccia di Londra (rotta <= movimento, atterrano sulla
  portaerei nella zona, capacita' della portaerei). Sicurezza di Londra con il calcolo di `capitale_minima` (`LeveItalia.minaccia`
  + `vittoria` sui difensori reali, bombardiere escluso): 2 caccia se senza entrambi la vittoria nemica < 30%, altrimenti 1 se senza
  uno < 30%, altrimenti 0 (`Taranto.cacciaDaMandare`). Difesa = navi nemiche + aerei che possono decollare in difesa
  (`ScrambleLogic` del motore). Vittoria >= 75%: si muovono flotta (prima) e aerei, ogni mossa controllata dal motore
  (`performMove`); sotto soglia nulla. Hard ripianifica senza le unita' mandate (il caccia di Malta non attacca la 96). Nel non
  combattimento tattico, bombardiere e caccia di Malta atterrano a Malta (prima di Hard, trattenuti). Registro `p13_taranto`
  (P13_TARANTO / P13_TARANTO_NO, con vittoria stimata, vittoria con le sole forze del Mediterraneo, caccia di Londra in portata,
  movimento/rotta, vittorie tedesche su Londra senza 0/1/2 caccia, caccia mandati e partiti, rifiuti del motore).
- **B `fabbriche_tenute`** (Asse; solo Germania, sopra impegno + assedio; non combattimento DOPO gli attacchi di Hard e prima del
  suo non combattimento, `playLevers`): per ogni fabbrica russa catturata (`Assedio.fabbricheCatturate`) guarnigione = minimo di
  unita' di terra con cui il miglior contrattacco nemico del prossimo turno (`LeveItalia.minaccia`, stima di Hard) vince < 30%
  (`FabbricheTenute.guarnigione`, ricerca di `LeveItalia.minimo`). Candidati in ordine: tedesche gia' li' (trattenute), le unita' di
  terra comprate nel turno fino alla capacita' della fabbrica (le piazza l'assedio; contate, non forzate), tedesche piu' vicine che
  NON si sono mosse nel turno, mai da ovest (`ovest` nei dati = Europa occidentale di P6), entro il movimento. Italiane presenti =
  difesa fissa, mai mosse. Oltre il minimo libere; nessuna minaccia = zero. Fabbriche in ordine di `fabbricheCatturate`. Registro
  `p13_fabbriche` (P13_FABBRICA, per fabbrica: vittoria prima/dopo, richiesta, presenti, alleati, tenute, da piazzare, spostate,
  mancanti; riga "dopo_piazzamento" con le unita' davvero presenti dopo il piazzamento).
- **C `bombardamento_mosca`** (Asse; solo Germania, sopra impegno + assedio; SOSTITUISCE `Assedio.bombarda` in
  `ProPlusTuning.reviewAttacks` quando acceso): ogni turno tedesco in guerra con la Russia tutti i bombardieri che raggiungono il
  bersaglio e possono atterrare (stesso controllo di `Assedio.raggiungibili`) bombardano la fabbrica di Mosca; a danno massimo la
  fabbrica russa che produce di piu'. Scorta (caccia) se il bersaglio ha intercettori, quanti gli intercettori: prima caccia non usati
  da Hard, poi caccia di attacchi di Hard stimati < 65% (tolti da quegli attacchi). In guerra con la Russia TUTTI i bombardieri
  tedeschi sono trattenuti fuori dagli attacchi di Hard all'acquisto (`trattenute`) e quelli fuori portata volano, nel non
  combattimento, alla base propria piu' vicina al bersaglio da cui lo raggiungono e tornano (2 x distanza <= movimento) con vittoria
  nemica stimata < 30% (`basi`). Acquisto (si AGGIUNGE): se i bombardieri tedeschi sono < 3 e l'assedio non ne compra, uno dalla quota
  dell'assedio (`Impegno`, `BombardamentoMosca.acquisto`), anche prima della guerra con la Russia. Registro `p13_bombardamento`
  (P13_BOMBARDIERE_ACQUISTO, P13_BOMBARDAMENTO_ESITO con bombardieri usati/persi, danno prima/dopo/inflitto, scorta;
  P13_BOMBARDAMENTO_NO; P13_BOMBARDIERE_BASE).
- **Diagnostica** (sola lettura, tutte le configurazioni): `MonitorP13` (`round[].p13`: tedeschi di terra nei territori
  originariamente russi, danno riparato dai russi nel loro acquisto, danno fatto dai tedeschi nella loro battaglia; al round 1 navi
  britanniche nel Mediterraneo (zone 92-99) dopo il turno italiano e gli scramble del round letti dalla storia della partita).
  `ConfrontoP13.blocco` (blocco `p13`): configurazione (000..111, r0, r1), cadute (Mosca, Ucraina, Leningrado, Stalingrado: Asse;
  Roma, Berlino: non Asse; Londra: Asse), fabbriche (cattura, prima perdita, perdite), per round (R1-R20: tedeschi a est, russi,
  prodotte e danno di Mosca, riparazioni, flotta/reddito/bonus/Egitto italiani), Taranto (battaglia britannica sulla 97 al round 1,
  esito, TUV, scramble, navi UK dopo l'Italia, riga della leva), battaglie del round 1 con i tedeschi (attacchi e contrattacchi, TUV
  per parte), registro delle leve. Sezione "P13" del riepilogo: tabella per configurazione, effetto di ogni leva (Fisher, 480 contro
  480), regressione logistica con tre leve e tre coppie + tabelle 2x2, r1 contro r0, meccanismo, registro, perdite tedesche al round 1
  per battaglia (media ± ds), Mosca per round.
- **CI**: `[prova13]` = 100, 010, 001, 000 x semi 2221-2225 (20 partite, una per job); `[completa]` P13 = 000..111 + r0, r1 x semi
  2221-2340 = 1200 partite in due blocchi (semi 2221-2280, poi 2281-2340; 5 partite per job), riepilogo parziale dopo il blocco 1
  (`publish1`); TUTTI i publish di `[completa]` scaricano gli artefatti UNO ALLA VOLTA dalla run stessa (`RUN_ID = github.run_id`;
  `[ripubblica]` usa lo stesso passo con la run scritta nel workflow).
- **Controllo di Hard che esclude gli aerei di Londra dalla zona 97 (sola lettura, punto A.5)**: `ProTerritoryManager.findAirMoveOptions`
  (chiamato da `findAttackOptions` con `isCombatMove` vero), blocco "Check if unit can land": con `remainingMoves < routeLength`
  l'aereo resta tra le opzioni solo se trova terra amica entro i movimenti rimasti o una portaerei possibile. (a) Il bombardiere:
  il raggio per gli attacchi propri e' `getUnitRange` = `unit.getMovementLeft()`, senza il +1 dell'aeroporto (il +1 fisso c'e' solo
  per gli attacchi nemici), e Hard pianifica il combattimento durante l'acquisto su una copia in cui `MoveDelegate.start()` (che da'
  il bonus) non e' ancora stato chiamato: raggio 6, rotta 5, resta 1, Malta e' a 2 ⇒ escluso. (b) I caccia: `possibleCarrierTerritories`
  si riempie solo `if (isCheckingEnemyAttacks || !isCombatMove)` (TODO nel codice: "add carriers to landing possibilities for
  non-enemy attacks"), quindi per i propri attacchi nessuna portaerei conta come atterraggio; senza bonus il caccia ha 4 e non arriva
  nemmeno alla zona. Non modificato.

### Scelte di P13 (fatte da solo, con il perche' e l'alternativa scartata)

1. **Taranto nel combattimento reale, prima di Hard**: li' il bonus dell'aeroporto e' gia' dato (bombardiere 7, caccia 5), sulla copia
   dell'acquisto no. Hard poi ripianifica senza le unita' mandate (come gli sbarchi di P6/P12).
2. **"Miglior attacco tedesco su Londra" = stima di Hard `getMax` (un solo nemico)**, come `capitale_minima`: e' il calcolo chiesto.
   Nelle prove locali la vittoria nemica su Londra senza un caccia e' 50-94% ⇒ la regola manda quasi sempre 0 caccia: e' l'esito della
   regola, non un difetto della leva.
3. **Fabbriche: le unita' da piazzare sono contate, non forzate** (il piazzamento resta di Hard/assedio); la riga "dopo_piazzamento"
   misura quante unita' ci sono davvero.
4. **Bombardamento: tutti i bombardieri trattenuti dalla guerra con la Russia + volo alla base** (dopo la prima prova locale: con la
   sola regola del testo i bombardieri comprati restavano 1-3 perche' Hard li usava negli attacchi e quelli in Germania non arrivavano
   a Mosca: raid solo da R6). E' una regola che spinge (porta i bombardieri dove servono), non un'attesa.
5. **Acquisto del bombardiere anche prima della guerra con la Russia**: il testo condiziona alla guerra solo il bombardamento.
6. **Scorta presa anche dagli attacchi di Hard < 65%** (il testo: "la scorta non serve a un attacco di Hard con vittoria stimata
   almeno 65%"): quei caccia vengono tolti dall'attacco.

### Partita vera: una sola voce "Pro+ (Europe 1940)" (step PF1)

Causa del problema di Matteo (USA in guerra con Colombia/Ecuador/Venezuela al R4 con "Alleati consigliati" spuntata): le nazioni erano
"Pro+ (AI)" (`ProPlusAi`), che non chiama mai `Stratega.registra` e quindi non legge le caselle: giocava la vecchia Pro+ (rischio, piani).
- **Nuova voce** `ProPlusEuropa1940Ai` ("Pro+ (Europe 1940)", `extends ProPlusStrategaAi`), unica voce Pro+ visibile, subito dopo "Hard
  (AI)" (`HeadedPlayerTypes.PRO_PLUS_EUROPA_1940_AI`). "Pro+ (AI)" e "Pro+ Stratega LLM (Europe 1940)" restano nel codice come tipi
  nascosti (`PlayerTypes.Type(label, false)`): `fromLabel` li crea ancora; `PlayerSelectorRow` aggiunge alla tendina della SOLA nazione
  l'etichetta vecchia letta dal salvataggio (`HeadedPlayerTypes.LEGACY_LABELS`). Autoplay invariato (`AutoplayRunner` crea le classi
  direttamente).
- **Tipo giocatore delle configurazioni misurate**: "Alleati finali" (P12 h5, P13 r0/r1 e 000..111) e "assedio" (Axis=impegno+assedio)
  usano `--tipo ...=stratega` = `ProPlusStrategaAi`, senza chiave (`DecisoreOperazione.reale`: "nessuna chiave Anthropic" ->
  RIPIEGO_NON_DISPONIBILE), interruttori da `--stratega-acceso`, `Decisori` REGOLE, `--tetto-strategia 70` (= default del file dati),
  rischio Equilibrato (ininfluente: `Ablazione` NUDO).
- **La nuova voce coincide**: `Stratega.registraEuropa1940(data, player, alleati, asse)` = stessa parte comune di `registra`
  (`registraBase`: nazione registrata, Ablazione NUDO, decisore LLM delle operazioni, tetto) + `Pro+ stratega senza llm: <alleanza>` = si
  (`DecisoreOperazione.trasporto` restituisce un trasporto "non disponibile" a ENTRAMBI i livelli: stesso ripiego dell'autoplay senza
  chiave, conta per il "paracadute: Hard" delle operazioni) + `Decisori` REGOLE + SOLO gli interruttori delle due caselle
  (`Stratega.ALLEATI_CONSIGLIATI` = 7, `ASSE_CONSIGLIATO` = impegno + assedio); gli altri interruttori del profilo sono ignorati. Nessun
  import della chiave, nessuna riga "Stratega LLM non disponibile" nel log (`conLlm()` falso; decisioni invariate). Test
  `PannelloConsigliatiTest.europa1940EqualsTheAutoplayConfigurations` (ogni interruttore, ablazione, decisori, nazioni uguali allo stato
  scritto da `AutoplayRunner.configure` + `registra` senza profilo).
- **Alleati consigliati = 7**: i sei di P12 + `taranto`. `fabbriche_tenute`, `bombardamento_mosca` spenti, fuori dal pannello. Asse
  invariato. La vecchia voce Stratega legge `taranto` dal profilo (`ProfiloStratega.taranto`).
- **Caselle salvate esplicitamente** (`alleati_consigliati`, `asse_consigliato` = si/no) nel profilo, marcatore `pannello=pf1`. Chiave
  assente (nessun profilo, profilo vecchio, mai scelta) = ACCESA. Un file con marcatore diverso da pf1 (nessuno, p11, p12) al caricamento
  perde le due chiavi e viene normalizzato con entrambe accese (scelta vecchia NON conservata: il significato delle caselle e' cambiato).
  Nessun file = nessuna normalizzazione: gli interruttori singoli restano spenti, quindi la vecchia voce in autoplay (nessun profilo in CI)
  non cambia. `StrategistPanel.apply` restituisce l'errore di salvataggio e il dialogo lo mostra (prima veniva ingoiato).
- **Caselle non spuntate alla riapertura (segnalazione di Matteo)**: nel codice il percorso OK -> `setAlleatiConsigliati` -> `salva()`
  (marcatore p12) -> `carica()` era corretto e coperto da test; non riprodotto. Possibili cause non verificabili da qui: dialogo chiuso
  senza OK (X o Esc = Annulla), salvataggio fallito in silenzio (ora segnalato). Test nuovi di andata e ritorno nel pannello.
- **Pannello ripulito**: in cima il riquadro "Pro+ (Europe 1940)" con le due caselle (`StrategistPanel.getConsigliatiPanel`), poi il
  diario; rischio/piano/stratega/fantasia e la sezione "Stratega (LLM)" dietro il pulsante "Impostazioni delle voci vecchie" (chiuso).
- Limite: la proprieta' "senza llm" e i Decisori sono per alleanza; mescolare nella stessa alleanza "Pro+ (Europe 1940)" e una voce
  vecchia caricata da un salvataggio spegne l'LLM anche per quella.
- **Tracciamento** (`ai/proplus/Tracciamento1940`, solo voce "Pro+ (Europe 1940)", a ogni acquisto dopo `registra`): proprieta'
  della partita `Pro+ stato maggiore tracciamento: <alleanza>` (JSON, salvata nel .tsvg: alleanza, round, nazione, `interruttori_attivi`
  = tutti quelli accesi compresi `liste`/`ombra` di default, `senza_llm`, `tipi_giocatore` = nome del tipo di ogni nazione); riga
  `tracciamento` (motivo `PF1_TURNO`) nel registro delle decisioni; una riga di log per alleanza all'avvio ("[Pro+] Pro+ (Europe 1940),
  avvio <alleanza> (R<n>): interruttori attivi [...], tipi giocatore {...}", segnata da `Pro+ stato maggiore avvio: <alleanza>`). Non
  legge nessuna decisione. NON e' nello storico dello stato maggiore (`Pro+ stato maggiore: <alleanza>`): con Ablazione NUDO lo stato
  maggiore non gira e creare quella proprieta' sembrerebbe un piano fissato.
- **Autoplay**: tipo `europa1940` (`--tipo Axis=europa1940,Allies=europa1940`) = `ProPlusEuropa1940Ai`; `--profilo-caselle
  Allies=si,Axis=si` scrive le due caselle in un profilo della partita (`<output>/profilo`, `ProfiloStratega.setAlleatiConsigliati`/
  `setAsseConsigliato` + `salva`, come l'OK del pannello) e lo fa leggere ai giocatori (`FOLDER_PROPERTY`). Gli interruttori arrivano
  dal profilo, non da `--stratega-acceso`. Le configurazioni esistenti non cambiano.

### Aerei nei propri attacchi (step P14)

Interruttore `aerei_corretti` (per alleanza, default spento, NON nel pannello; autoplay `--stratega-acceso Axis=aerei_corretti` anche
con `--tipo ...=europa1940`, sopra le caselle). Spento = Hard: tre agganci nuovi in `ProTuning` con default = Hard
(`ownAttackAirRange`, `ownAttackCarrierLandings`, `ownAttackAirOptionAdded`), usati in `ProTerritoryManager.findAirMoveOptions` solo per
i propri attacchi reali (`isCombatMove && !isCheckingEnemyAttacks && !isIgnoringRelationships`, giocatore = quello del `ProData`; il
calcolo dei bersagli e' in `AirTargets.find`, stessa logica di prima) e in `ProCombatMoveAi.canAirSafelyLandAfterAttack` (raggio).
Codice Pro+: `ai/proplus/AereiCorretti` (+ `ProPlusTuning`, `ProPlusAi.landOnCarriers` e registro dopo il combattimento).
- **Aeroporto**: raggio = movimento + bonus come `MoveDelegate.giveBonusMovementToUnits` (miglior `givesMovement` di un'unita' alleata
  nel territorio, non disabilitata: aeroporto danneggiato oltre `maxOperationalDamage` = nessun bonus; 0 senza la proprieta' "Units May
  Give Bonus Movement"); se l'aereo si e' gia' mosso nel turno resta `getMovementLeft()` (il bonus e' gia' dato). Serve perche' Hard
  pianifica il combattimento all'acquisto su una copia dove `MoveDelegate.start()` non ha ancora dato il bonus.
- **Portaerei** (criterio): conta una portaerei propria o alleata in una zona SENZA unita' nemiche (nessuna battaglia li' nel turno), che
  il piano di Hard NON muove, con posto libero (capacita' meno aerei che restano). Dopo che Hard ha scelto gli attacchi
  (`reviewAttacks` -> `AereiCorretti.rivedi`) ogni aereo che puo' atterrare solo su una portaerei riceve un posto in una zona raggiungibile
  con il movimento rimasto (prima la propria portaerei, poi le altre; il raggio piu' corto per primo), altrimenti esce dall'attacco. Nel non
  combattimento, PRIMA di ogni altra mossa (`ProPlusAi.landOnCarriers`), gli aerei assegnati volano alla loro portaerei (mossa controllata
  dal motore) e loro e le portaerei proprie della zona restano ferme (`ProPlusTuning.holdLandings`, unite in `heldUnits`).
- Registro `p14_aerei`: P14_AEREI (dopo il combattimento: opzioni aggiunte per motivo, attacchi dell'ultimo piano con gli aerei aggiunti e
  la vittoria stimata, tolti, assegnati, al R1 `primo_piano` = aerei del primo piano di Hard "da>bersaglio:tipo"), P14_ATTERRAGGIO
  (assegnati, atterrati, gia' a posto, distrutti prima, rifiutati dal motore). Autoplay: `MonitorP14` (eventi "could not land" della storia
  per round e nazione, tutte le configurazioni), `ConfrontoP14` (blocco `p14`, sezione "P14"), `--profilo-caselle` passato dal workflow.
- CI: `[prova14]` = 00, 10, 01, 11 x semi 2347-2351; `[completa]` P14 = stesse 4 x semi 2352-2471 (480 partite, un blocco, 5 per job).
  Un commit con il tag deve cambiare un file non `.md` (con `paths-ignore` un commit vuoto non lancia nulla: 75ccc7b).

### Scelte di P14 (fatte da solo, con il perche' e l'alternativa scartata)

1. **Portaerei solo in zone senza nemici e non mosse dal piano**: e' il criterio piu' semplice che il motore rende legale in ogni caso (la
   zona non puo' essere attaccata nel mio turno). Scartato: la portaerei nella zona attaccata con battaglia stimata vinta (dipende dall'esito
   e da come Hard muove la portaerei; piu' casi d'errore).
2. **Assegnazione del posto dopo il piano di Hard, non nelle opzioni**: le opzioni dicono solo "puo'", il posto e' contato una volta per
   aereo e senza posto l'aereo esce dall'attacco. Il validatore del motore NON conta i posti gia' promessi ad altri aerei (TODO in
   `AirMovementValidator`): per questo il conto lo fa Pro+.
3. **Atterraggio prima di ogni altra mossa del non combattimento** (le operazioni e le leve muovono navi): non basta, vedi i problemi aperti.
4. **Raggio corretto anche in `canAirSafelyLandAfterAttack`** (il controllo "meta' del raggio" di Hard): e' lo stesso raggio.

### Correzioni dalla partita vera (step PV1)

Tre interruttori dell'alleanza Alleati (default spenti, `pv1.json`; autoplay `--stratega-acceso Allies=usa_carico+capitale_oltranza+
ponte_alleato` sopra le caselle, tipo `europa1940`; NON nel pannello finche' non c'e' il risultato). Spenti = Pro+ di prima: nessun
codice nuovo agisce (`LevePv1Test.allOffNothingActs`); Hard intoccata (nessun aggancio nuovo in `ai/pro`). Nessun nome nel codice.
- **A `usa_carico`** (USA, a inizio acquisto, ogni round): porto = zone di mare dove piazzano le fabbriche USA; trasporti VUOTI propri
  nel porto x `posti_per_trasporto` (2) meno le unita' di terra caricabili gia' nelle terre proprie accanto al porto = unita' da
  comprare, tipi = il carico di un trasporto scelto da Hard (`ForzaSbarco.riempi`, efficienza anfibia) tagliato a 2 e ripetuto, entro
  PU e posti delle fabbriche del porto. Ordini obbligati `pv1 carico <tipo>` PRIMA di ogni altro ordine (`UsaCarico.prima`: davanti a
  quelli di `usa_proporzione`), quota 100, nessun tetto della strategia; il resto dei PU a Hard. Nessun trasporto tolto o vietato.
- **B `capitale_oltranza`** (Russia): minacciata = miglior attacco di Germania/Italia al turno dopo (stima di Hard,
  `LeveItalia.minaccia`) vince > 30% contro le unita' in capitale. B3 all'acquisto: tutti i PU nel tipo di terra con piu' difesa per
  PU (fanteria) piazzato in capitale (obbligato con `factory`), quota 100. B1 nel combattimento (`reviewAttacks`, anche sulla copia di
  Hard): un attacco che usa un'unita' di terra della capitale resta solo se il bersaglio e' adiacente e la vittoria stimata >= 70%,
  altrimenti l'attacco intero e' tolto. B1+B2 nel non combattimento prima di Hard (minaccia ricalcolata): ogni unita' di terra russa
  che arriva in capitale per terra propria/alleata in questo turno ci va, poi tutte le unita' di terra in capitale sono trattenute. B4:
  capitale persa = niente (Hard).
- **C `ponte_alleato`** (Regno Unito + USA). C1 (il motore lo permette: `MoveValidator.java:1201` vieta solo di scaricare da un
  trasporto alleato nello stesso turno del carico; ordine dei turni Germania, Russia, USA, Regno Unito, Italia, Francia): turno
  britannico, prima di Hard, le unita' britanniche di terra in America (lista `america`) non mosse si caricano sui trasporti USA vuoti
  (o con solo truppe britanniche) delle zone accanto senza nemici; turno USA: quei trasporti sono fuori dalle mosse di Hard
  (combattimento e non combattimento) e DOPO il non combattimento di Hard navigano verso una zona accanto alla testa di ponte (territorio
  di `teste_di_ponte` alleato con piu' unita' USA; se nessuna, `riserva` = Londra) con vittoria nemica <= 40% contro le unita' alleate
  della zona, altrimenti la zona sicura piu' avanti sulla rotta, altrimenti restano; turno britannico dopo: le truppe a bordo (non
  caricate nel turno) sbarcano nel non combattimento nella testa di ponte o a Londra se adiacenti. Le truppe a bordo sono fuori dalle
  mosse di Hard britanniche. **Londra non e' toccata** (C1 solo per le truppe in America: la guarnigione di Hard di Londra non si
  calcola fuori dal non combattimento di Hard). C2: le altre unita' britanniche in America fuori dai `porti` (Quebec, New Brunswick,
  Eastern US) tornano verso il porto piu' vicino per terra; tutte quelle in America sono trattenute nel non combattimento (il
  combattimento di Hard resta).
- **Registro** (`pv1_usa_carico`: PV1_CARICO_COMPRATO/NESSUNO con trasporti vuoti, truppe al porto, richieste, ordinate, comprate;
  PV1_CARICO_FINE_TURNO trasporti vuoti a fine turno USA; `pv1_capitale`: PV1_CAPITALE_MINACCIATA/SICURA/CADUTA all'acquisto con
  minaccia, unita' in capitale, comprate; PV1_CAPITALE_TENUTA/NC_SICURA nel non combattimento con rientrate, attacchi tolti, minaccia
  dopo; `pv1_ponte_alleato`: PV1_PONTE_REGNO_UNITO caricate, scaricate, ferme al porto, in America, a bordo USA; PV1_PONTE_NAVIGA/FERMI).
- **Autoplay**: `MonitorPv1` (`round[].pv1`, tutte le configurazioni: trasporti USA nel porto e vuoti, britannici in America e a bordo
  di trasporti alleati, TUV di terra tedesco, proprietari di Normandy e Norway), `ConfrontoPv1` (blocco `pv1`: Mosca dal blocco p13,
  TUV R8/R12, vuoti R8/R12, sbarcate USA/UK, Normandy/Norway tenute al round dopo uno sbarco, UK in America R8, conteggi del registro;
  sezione "PV1" con Fisher pv1 contro base e le ablazioni). La sezione P14 non si scrive quando ci sono partite PV1.
- **Risultato** (run lunga 240 partite + ablazione 120): nessun effetto significativo, pv1 piu' debole (55% contro 67% di vittorie
  Alleate, p 0,085); restano spenti. Vedi "Step PV1" nel log.
- CI: `[provapv1]` = base, pv1 x semi 2472-2475 (8 partite, una per job); `[completa]` = base, pv1 x semi 2476-2595 (240 partite, 3 per
  job = 80 job); `[ablazionepv1]` = A, B, C da soli x semi 2476-2515 (120 partite, 3 per job).

### Russia e Ucraina (step P15)

**Parte 1 — `ponte_alleato` nella casella.** "Alleati consigliati" = 8 interruttori: i 7 di PF1 + `ponte_alleato`
(`Stratega.ALLEATI_CONSIGLIATI`). La voce "Pro+ (Europe 1940)" legge la casella, quindi un profilo esistente con la casella
spuntata accende anche il ponte senza altro; per la voce vecchia "Stratega LLM" il profilo ha la chiave `ponte_alleato`
(scritta da `setAlleatiConsigliati`; al caricamento un profilo pf1 con `alleati_consigliati=si` esplicito e senza la chiave
la riceve accesa). Un salvataggio con 7 interruttori riceve l'ottavo alla registrazione successiva (`aggiungi` aggiunge
soltanto). `usa_carico` e `capitale_oltranza` restano spenti e fuori. Configurazioni autoplay con `--stratega-acceso` invariate;
quelle con `--profilo-caselle` (europa1940) ora hanno 8 interruttori. Pannello e `LEGGIMI.txt`: una frase in piu'.

**Parte 2 — due interruttori russi (Alleati, default spenti, fuori dalla casella, `p15.json`).**
- **A `ucraina_contrattacco`** (spinge): nel combattimento russo DOPO quello di Hard (tutti gli attacchi di Hard restano).
  Bersagli: Ukraine e Novgorod se dell'Asse, poi i territori di terra adiacenti a Ukraine dell'Asse (ordine alfabetico; nella
  mappa: Bessarabia, Bryansk, Rostov, Western Ukraine). Mai un neutrale (proprietario nell'alleanza Axis e in guerra), solo
  in guerra con la Germania (A3). Bersaglio con unita' russe non infrastruttura = gia' attaccato da Hard (lasciato). Forze:
  unita' di terra russe con attacco > 0 che arrivano questo turno per terra propria/alleata senza nemici (entro 3 caselle);
  prima quelle fuori dalla capitale (piu' vicine, piu' forti), aggiunte fino a stima >= 90% o esaurimento (calcolatore
  ogni 2 unita'); se l'attacco non basta, quelle della capitale una alla volta finche' la vittoria tedesca su Mosca al turno
  dopo senza di loro resta <= riferimento + 10 (A2, `LeveItalia.minaccia`). Esegue se vittoria >= 60% E TUV Asse ucciso >=
  1,3 x TUV russo perso (medie del calcolatore). Bersaglio senza difensori: un'unita' (la meno cara).
- **B `ucraina_presidio`** (trattiene solo se tiene): nel non combattimento PRIMA di Hard, Ukraine russa con vittoria
  dell'Asse al turno dopo >= 40%: unita' russe di terra (difesa > 0) che arrivano, piu' vicine prima, aggiunte una alla volta
  fino sotto il 40% (le unita' di Mosca escluse se scoprono Mosca oltre +10 punti); se nemmeno tutte bastano nessuna si muove
  (B2). B3 al piazzamento PRIMA di Hard: Ukraine con fabbrica ancora minacciata: le unita' di terra comprate (difesa/costo)
  entro i posti della fabbrica fino sotto il 40%, nessuna se non basta; il resto lo piazza Hard.
- **Registro** `p15_contrattacco` (P15_A_ESEGUITO/RINUNCIA/HARD con vittoria, TUV stimati, Mosca prima/dopo; P15_A_ESITO
  con TUV reali e preso si'/no), `p15_presidio` (P15_B_SICURA/SPOSTATE/RINUNCIA/PIAZZATE/PIAZZA_RINUNCIA con minaccia
  prima/dopo), `p15_ucraina` (P15_FINE_TURNO: Ukraine e Novgorod russe a fine turno russo).
- **Autoplay**: blocco `p15` (owners R4-R6 e TUV R6/R8 dal blocco `p4`, uccise dagli attacchi russi R4-R6, reddito russo R6,
  Mosca dal blocco p13, turni USA del punto 1.3, somme del registro); sezione "P15" (2x2, due Fisher, leve, tabella 1.3);
  `MonitorUsaPorto` (fine piazzamento USA: trasporti vuoti al porto, terra in Eastern/Central US, zone delle navi nuove con le
  unita' nemiche vicine come le conta `territoryHasLocalNavalSuperiority`: proxy, non i numeri di Hard).
- CI: `[provap15]` = 00, 10, 01, 11 x semi 2636-2638 (12 partite, una per job); `[completa]` P15 = stesse 4 x semi da 2639
  (3 per job).

### Germania veloce e guerra dal R3 (step P16)

Due interruttori dell'Asse (default spenti, `p16.json`), sopra impegno + assedio, NON nella casella "Asse consigliato"
finche' non misurati; autoplay `--stratega-acceso Axis=...+germania_veloce+guerra_russia_r3` sopra le caselle (tipo
`europa1940`) e `--quota-veloce Axis=70|90` (proprieta' `Pro+ germania veloce quota: <alleanza>`, default 70 del file).
Spenti = nessun codice nuovo agisce (`LeveP16Test.allOffNothingActs`; `ProTuning.reviewPurchase` default false).
Nessun nome nel codice (test sul sorgente).
- **A `germania_veloce`** (`GermaniaVeloce`, aggancio nuovo `ProTuning.reviewPurchase` chiamato in `ProPurchaseAi.purchase`
  dopo l'aggiunta delle fabbriche, passo del diario "review"): ogni acquisto tedesco finche' Mosca e' russa, sulle unita' di
  terra comprate (piano dell'impegno + Hard; non navi, aerei, contraerea): almeno Q% dei PU di terra in carri +
  meccanizzate (almeno 1 carro ogni 2 meccanizzate), piazzate nella fabbrica con posto piu' vicina a Mosca; si tolgono le
  unita' lente piu' vicine a Mosca (poi piu' care) finche' la quota e' raggiunta; i PU che avanzano tornano in unita'
  lente nelle fabbriche di casa. Minaccia: per Germany, Western Germany, France miglior attacco nemico del prossimo turno
  (stima di Hard `LeveItalia.minaccia`) contro i difensori del tabellone reale a inizio turno (`Stato.inizio`, per id):
  >= 40% ⇒ le unita' comprate da Hard li' che la portano sotto il 40% restano (difesa per PU), la quota vale sul resto;
  se nemmeno tutte bastano, quota sospesa. Registro `p16_veloce` (P16_VELOCE / _MINACCIA / _SOSPESA: q, minaccia,
  territorio, vittorie, pu_difesa, pu_terra, pu_veloci, quota_hard_pct, quota_realizzata_pct, carri, meccanizzate,
  tolte, aggiunte).
- **B `guerra_russia_r3`** (`LeveP16.guerra`, primo controllo di `ProPlusTuning.warDecision`): Germania mai in guerra con
  la Russia prima del suo turno del R3, Italia mai prima della Germania (FORBIDDEN); decade se la Russia e' gia' in
  guerra con Germania o Italia o se Londra non e' del Regno Unito. Le operazioni restano in preparazione (nessuna
  cancellazione: nessun codice le tocca). Registro `p16_guerra` (P16_GUERRA_VIETATA / P16_GUERRA_DECADUTA).
- **Dove si decide oggi la guerra al R2**: con la voce "Pro+ (Europe 1940)" (Ablazione NUDO, nessun piano)
  `ProPlusTuning.warDecision` risponde HARD e decide il tiro casuale di Hard in `ProPoliticsAi.java:155-166`
  (`warChance = roundFactor + attackPct*(1+10*roundFactor)`, `Math.random()` a riga 160, `if (random <= warChance)` a 162).
- Autoplay: `MonitorP16` (round[].p16: tedeschi a est e veloci, russi, proprietari di Germany/Western Germany/France,
  round e nazione della guerra Germania-Russia e Italia-Russia), blocco `p16` (`ConfrontoP16`), sezione "P16" del
  riepilogo generale (P14 non scritta con partite P16). CI: `[provap16]` = G0, G70, G90, GR, G70R, G90R x seme 2739;
  `[completa]` = le 6 x semi 2739-2838 (600 partite, 16 round, tre blocchi con riepilogo parziale).

### Asse consigliato a quattro interruttori e conferma a partita lunga (step P16b)

- **Casella "Asse consigliato"** (commit d1629bb) = `impegno` + `assedio` + `germania_veloce` (quota 90) + `guerra_russia_r3`
  (`Stratega.ASSE_CONSIGLIATO`, `Stratega.QUOTA_VELOCE_CONSIGLIATA`). La quota 90 e' scritta alla registrazione SOLO se la
  partita non ne ha gia' una (`--quota-veloce` dell'autoplay, un salvataggio). Profilo: chiavi `germania_veloce`,
  `guerra_russia_r3` (scritte da `setAsseConsigliato`, lette dalla voce vecchia "Stratega LLM"); un profilo pf1 con
  `asse_consigliato=si` esplicito e senza la chiave le riceve accese al caricamento (come `ponte_alleato` in P15); un profilo
  senza marcatore pf1 viene normalizzato con le caselle accese; un salvataggio con impegno+assedio riceve le due leve alla
  registrazione successiva. Logica delle leve invariata. Test: `PannelloConsigliatiTest` (+5), `LeveP16Test`,
  `StrategistPanelTest`.
- **Autoplay P16b**: `[completa]` = G0 (`impegno+assedio`), G90 (`+germania_veloce`), G90R (`+germania_veloce+guerra_russia_r3`)
  x semi 2839-2988 = 450 partite, tre blocchi di 50 semi, 3 partite per job, fino alla vittoria con tetto 60 round / 120 minuti.
  Configurazioni ESPLICITE: `--profilo-caselle Allies=si,Axis=no` + `--stratega-acceso Axis=...` + `--quota-veloce Axis=90`
  (la casella dell'Asse non e' usata: G0 resta impegno + assedio). `ConfrontoP16.codice` toglie impegno/assedio dagli
  interruttori dell'Asse (stesso codice di P16); test `ConfrontoP16Test` e
  `PannelloConsigliatiTest.theAutoplayConfigurationsOfP16bAreExplicit`. Sottosezione "P16b: partite lunghe" del riepilogo
  (scritta con tetto > 16 round): vittorie finali, Fisher contro G0 (soglia 0,025), vittorie Asse entro R16, round medio della
  vittoria, Mosca <= R10 / <= R14, Roma e Berlino cadute col round medio, stalli; G90R contro G90 descrittivo.
- **Errore del calcolatore** ("Can't calculate while operation is still running!"): nei job delle partite complete una partita
  persa cosi' viene rigiocata UNA volta con lo stesso seme (cartella del primo tentativo in `scarti/`, fuori dagli artefatti).

## Come configurare lo stratega

Per Matteo e gli amici (stesso testo, piu' corto, nel `LEGGIMI.txt` dello zip):
0. **Step PF1**: per le partite nuove la voce e' "Pro+ (Europe 1940)", senza LLM. Quanto segue vale solo per le voci vecchie
   ("Pro+ Stratega LLM", "Pro+ (AI)") dei salvataggi vecchi, impostazioni dietro "Impostazioni delle voci vecchie".
1. **Senza fare nulla** Pro+ gioca con le regole di sempre (gratis, nessuna rete).
2. **Con Claude Code** (abbonamento Claude Pro o Max; il piano gratuito NON include Claude Code): installarlo e fare
   il login una volta (dal sito di Claude Code), poi nel pannello "Impostazioni Pro+" mettere "Stratega" su
   **Automatico** (o "Claude installato"). "Stato rilevato" deve dire "✓ Claude Code trovato".
3. **Con una chiave API** (consigliato Claude Haiku: console Anthropic → API keys, servono crediti prepagati):
   - modo piu' semplice: salvare un file `chiave-stratega.txt` accanto ad `avvia.bat` con dentro solo la chiave;
     all'apertura del pannello viene importata e il gioco propone di cancellare il file (rispondere Si');
   - oppure incollarla nel campo "Chiave API" e premere **Salva**; **Prova connessione** dice subito se funziona
     (chiave giusta: "✓ Connessione riuscita"; sbagliata: "✗ chiave rifiutata da Haiku ...");
   - mettere "Stratega" su **Automatico** o **Chiave API** per le alleanze che si vogliono far decidere all'LLM.
4. **Fantasia** 1-5 (2 di default): 1 = segue i piani classici, 5 = cerca finte e mosse inattese (sempre entro i
   paletti).
5. **Costo**: con Haiku pochi centesimi per partita (vedi il diario: "Stratega, uso della partita finora", separato
   tra Stratega e Ordini del turno); con Claude Code compreso nell'abbonamento. Tetto di 100 chiamate per partita
   modificabile (una partita da 12 round: 36-48 chiamate con un'alleanza all'LLM, ~85 con entrambe).
6. **Rimuovere la chiave**: pulsante "Rimuovi" (la chiave sta solo in `%USERPROFILE%\.triplea-proplus\stratega.properties`).
7. Se qualcosa non va (rete, credito finito, chiave revocata) il diario scrive "stratega non disponibile (...)": quel
   round decidono le regole, la partita continua.
- DeepSeek e Groq sono selezionabili ma i loro modelli e prezzi NON sono stati verificati sui siti ufficiali
  (bloccati dalla sandbox): da provare con "Prova connessione" prima di usarli.

## Log degli step

### Step 0 — setup e build (2026-11-06)
- Fork `main` verificato identico a upstream `main` (commit a99d908). Branch `proplus` creato da lì.
- Nota: upstream `main` è 22+ commit avanti al tag `2026-11.16.15870` installato da Matteo, quasi
  tutti fix/feature della ProAi ("Hard"/"Hard Beta"). Salvataggi compatibili (nessuna classe
  serializzata di stato toccata), ma il comportamento dell'AI "Hard" della build Pro+ può già
  differire dalla 15870 ufficiale: per confronti A/B usare la build Pro+ con "Hard (AI)" come
  baseline, non l'installazione ufficiale.
- Aggiunti: questa sezione di CLAUDE.md, `proplus/dist/avvia.bat`, `proplus/dist/LEGGIMI.txt`,
  `.github/workflows/proplus-release.yml`. Nessuna modifica a codice di gioco/AI.

### Step 0bis — aggiornamento automatico + isolamento dati (2026-11-06)
- Aggiunti/modificati: `proplus/dist/aggiorna.ps1` (nuovo), `proplus/dist/build-info.txt` (nuovo,
  template), `proplus/ci/test-aggiorna.ps1` (nuovo, test CI), `proplus/dist/avvia.bat` (ora
  lanciatore sottile con auto-update + display versione), `proplus/dist/LEGGIMI.txt`,
  `.github/workflows/proplus-release.yml` (zip con aggiorna.ps1/build-info.txt + job
  `powershell-tests` su windows-latest che fa da gate). Nessuna modifica a codice di gioco/AI.
- Meccanismo di update e self-update: vedi sezione "Aggiornamento automatico (step 0bis)" sopra.
- **Punto 7 — isolamento dati Pro+: NON applicato (richiederebbe modifiche al codice).** Fatti:
  - Cartella utente (salvataggi + autosave + `optionCache` + mappe di default): deriva da
    `ClientFileSystemHelper.getUserRootFolder()` = `{user.home}/Documents/triplea` (o
    `{user.home}/triplea`). Dipende solo dalla proprietà JVM standard `user.home`; non esiste una
    proprietà dedicata per la cartella utente.
  - Impostazioni: `Preferences.userNodeForPackage(ClientSetting.class)` ⇒ su Windows registro
    HKCU `...\JavaSoft\Prefs\...`. **Non** dipende da `user.home`; non c'è switch JVM supportato
    per spostarle su file senza una `PreferencesFactory` custom (= codice / jar extra).
  - Cartella mappe e cartella salvataggi sono `ClientSetting` (`mapFolderOverride`,
    `saveGamesFolderPath`), valori nel registro; modificabili solo da GUI, non da proprietà di
    sistema (`triplea.map.folder` in `tools/util/ToolArguments` serve solo ai tool di map-making,
    non al client).
  - Conseguenza: l'unica leva senza codice è `-Duser.home=<cartella Pro+>`, ma sposta TUTTA la
    cartella utente (inclusa `downloadedMaps` ⇒ costringerebbe a riscaricare le mappe, contro il
    requisito "mappe condivise") e **non** isola comunque le impostazioni (registro). Quindi
    l'obiettivo "autosave+preferenze isolati, mappe condivise" non è raggiungibile a norma del
    vincolo "niente modifiche al codice di gioco". `avvia.bat` lasciato invariato su questo punto.
  - Opzione futura (SE si potesse toccare il codice o aggiungere un piccolo helper): leggere una
    proprietà/variabile Pro+ in `getUserRootFolder()` per salvataggi/autosave, più una
    `PreferencesFactory` su file per le impostazioni, tenendo `mapFolderOverride` sulla cartella
    condivisa. Fuori dallo scope dello step 0bis.

### Step 0bis-fix — aggiorna.ps1 falliva al primo comando (2026-11-06)
- Bug in produzione (PC di Matteo, doppio click su `avvia.bat`): `aggiorna.ps1 : Cannot bind argument
  to parameter 'Path' because it is an empty string` (`ParameterArgumentValidationErrorEmptyString
  NotAllowed`). Il default `$InstallDir = $PSScriptRoot` risultava vuoto in Windows PowerShell 5.1
  con `-File` senza `-InstallDir`; `Join-Path` falliva prima di ogni try/catch ⇒ update mai partito,
  `version.txt` mai scritto (avvia.bat proseguiva con la build locale per via dell'exit code ≠ 10).
- Perché la CI non l'ha visto: gli scenari 1-5 passavano sempre `-InstallDir` esplicito.
- Fix: `-InstallDir "%HERE%."` in avvia.bat; fallback `$MyInvocation.MyCommand.Path` /
  `$PSCommandPath` + `GetFullPath` in aggiorna.ps1; `trap` globale (avviso giallo + exit 0).
- Test nuovi (windows-latest): 7) `powershell.exe -File` senza `-InstallDir` da altra working dir;
  8) end-to-end `cmd.exe /c avvia.bat` su installazione vecchia senza `version.txt` contro il mock;
  9) come 7 e 8 in un percorso con spazi e parentesi (`...\con spazi\TripleA Pro+ (1)`). Copie di
  avvia.bat/aggiorna.ps1 nei test ora in CRLF come nello zip.
- Effetto per chi ha la build buggata: il suo `aggiorna.ps1` vecchio non può aggiornarsi da solo ⇒
  serve UN download manuale dello zip nuovo.

### Step 0bis-fix2 — sostituzione del jar falliva (2026-11-06)
- Bug segnalato dal PC di Matteo dopo 0bis-fix: `[avviso] errore durante l'aggiornamento (Cannot
  create a file when that file already exists.)`; restava `TripleA-ProPlus.jar.tmp` accanto al jar
  vecchio, `version.txt` non scritto. Causa: `Move-Item $jarTmp $jarPath -Force`.
- Perché la CI non l'ha visto: gli scenari 1/7/8/9 avevano già il jar presente e passavano. Sul
  runner (NTFS, Windows recente) la cancellazione di un file libera subito il nome (semantica
  POSIX), anche se un altro processo lo tiene aperto: `Move-Item -Force` riesce sempre. Verificato:
  lo scenario 10 (jar tenuto aperto con condivisione Read/Write/Delete) è passato anche sul codice
  VECCHIO (run 42234434013). Riprodotto invece su un disco virtuale **FAT32** (scenario 11, creato
  con diskpart): il vecchio `Move-Item -Force` fallisce con lo stesso identico messaggio del PC di
  Matteo, il codice nuovo passa (run 42234810413). Sul PC reale la condizione equivalente è
  probabilmente un file aperto da antivirus/sync/indicizzatore su un volume o filtro che non libera
  subito il nome (FAT/exFAT, cartella sincronizzata, ecc.): non verificato quale.
- Fix: `[IO.File]::Copy(tmp, jar, $true)` + rimozione `.tmp` (soluzione verificata da Matteo) +
  controllo dimensione; rimozione di un `.tmp` residuo a ogni avvio; nello script di swap di
  avvia.bat `move /y` → `copy /y` + `del`. Il jar non è più sostituito in modo atomico: se la copia
  si interrompesse a metà il jar sarebbe rotto (il controllo dimensione lo segnala, l'avvio
  successivo riscarica perché `version.txt` non è aggiornato).

### Step 1 — identità "Pro+" (2026-11-06)
- Nuovo tipo giocatore "Pro+ (AI)" = `ProPlusAi extends ProAi`, zero cambi di logica (vedi "Dove
  vive Pro+"). Log AI: righe `[Pro+] <nazione> purchase|combat move|non-combat move|place` all'inizio
  di ogni fase (il resto del log è quello della ProAi, che è statico e non sa quale AI lo chiama).
- Titolo finestre "TripleA Pro+ <versione>" + "(Pro+)" nel riquadro info. Nessuna classe Pro
  (`ai/pro/**`) modificata.
- File toccati: nuovi `ProPlusAi`, `ProPlusBranding`, `ProPlusAiTest`; modificati
  `HeadedPlayerTypes`, `MainFrame`, `TripleAFrame`, `GameSelectorPanel`, `HeadedPlayerTypesTest`.

#### Salvataggi (verificato su codice + test `ProPlusAiTest.savegameKeepsProPlusPlayerType`)
Nel salvataggio NON finisce nessuna classe AI: il tipo di giocatore è solo la stringa
`GamePlayer.whoAmI` (es. `"AI:Pro+ (AI)"`), scritta da `ServerGame` (riga 679) all'avvio/caricamento.
Al caricamento `SetupPanel`/`ServerSetupPanel` leggono `GamePlayer.currentPlayers()` e cercano
l'etichetta tra i tipi disponibili.
- a) Save Pro+ → build Pro+: l'etichetta esiste ⇒ "Pro+ (AI)" preselezionata. OK (test round-trip).
- b) Save Pro+ → TripleA ufficiale: il file si apre (nessuna classe nuova serializzata). L'etichetta
  non esiste ⇒ nessun errore, si ripiega: `PlayerSelectorRow.setDefaultPlayerType()` (partita
  locale) / `ServerSetupPanel.determinePlayerType()` (host di rete) ⇒ "Hard (AI)" se la nazione ha
  `defaultType="AI"` nell'XML (o nome che inizia con "Neutral"/"AI" in rete), "Does Nothing (AI)" se
  `defaultType="DoesNothing"`, altrimenti **Human**. In pratica: le nazioni Pro+ si riaprono come
  Human e vanno rimesse su "Hard (AI)" a mano (c'è il menu "Set all to"). Nessuna soluzione da
  implementare: comportamento accettabile; se servisse, si potrebbe salvare nel `whoAmI` l'etichetta
  "Hard (AI)" + un marcatore Pro+ altrove, ma tocca `ServerGame` (logica salvataggi) ⇒ non fatto.
  Non verificato eseguendo l'exe ufficiale: il codice di caricamento coinvolto è identico a upstream.
- c) Save ufficiale → build Pro+: stesso formato/stesse classi (nessuna classe serializzata
  toccata) ⇒ OK; le etichette ufficiali ("Hard (AI)", ecc.) esistono anche nella build Pro+.

#### Piano punto 4 — come Pro+ sovrascriverà soglie e valori (analisi; realizzato nello step 2)
Fatto chiave: tutte le funzioni Pro ricevono già l'oggetto `ProData` (anche le simulazioni di
acquisto, che riusano lo stesso `ProData` via `initializeSimulation`). Quindi il punto di aggancio
naturale è `ProData`, senza toccare `ProCombatMoveAi`/`ProNonCombatMoveAi`/`ProPurchaseAi`.
- Soglie di rischio — `ai/pro/ProData.java`:
  - righe 35-36: `winPercentage = 95`, `minWinPercentage = 75` (Low Luck);
  - righe 95-98 (`hiddenInitialize`): con dadi normali diventano 90 / 65.
  - Usate in `ProCombatMoveAi` (es. righe 471-473, 513, 693, 1290, 1657, 1926, 2039) e
    `ProNonCombatMoveAi` (es. 689, 893-897, 938-942, 1029-1030, 1216, 2192, 2204, 2473).
  - Altre soglie hard-coded da inventariare nello step 2: `AbstractProAi.AIR_DECIDES_THRESHOLD=50`
    (riga 68), `ProCombatMoveAi` STRAFE_MARGIN/TRADE_COUNTER_WEIGHT (righe 56-64),
    `ProCasualtyUtils` HOLD_CHANCE_* (righe 26-28), `ProOddsCalculator.BORDERLINE_CAPTURE_PERCENTAGE`.
- Valore territori / victory city — `ai/pro/util/ProTerritoryValueUtils.java`:
  - `findTerritoryAttackValue` righe 41-42: `3.0 * produzione * (factory+1)` e `3.0 * victoryCityValue`;
  - `victoryCityValue` righe 60-72: **oggi vale 0 fuori da Hard Beta** (`!proData.isBeta()`), poi
    `victoryCity * ProCasualtyUtils.VICTORY_CITY_VALUE` (=5, `ProCasualtyUtils.java:29`);
  - `findEnemyCapitalsAndFactoriesValue` riga 276: fattore `* 32` (non riceve `ProData`).
- Refactoring neutro proposto (step 2, comportamento ProAi invariato, verificabile con i test Pro):
  1. Nuova interfaccia `ProTuning` in `ai/pro/` con metodi default che restituiscono ESATTAMENTE i
     valori attuali (winPct 95/90, minWinPct 75/65, `valuesVictoryCities()` = beta,
     `victoryCityValue()` = 5, moltiplicatori 3.0 / 32 ...).
  2. `ProData`: campo `ProTuning tuning` + costruttore `ProData(boolean beta, ProTuning tuning)`;
     i costruttori esistenti usano il default. `hiddenInitialize` legge le soglie da `tuning`
     invece che dai letterali (righe 35-36, 95-98).
  3. `ProAi`: costruttore `protected ProAi(String name, String label, ProData proData)` (oggi
     `ProData` è creato dentro il costruttore, riga 18) così `ProPlusAi` passa il suo `ProData`.
  4. `ProTerritoryValueUtils.victoryCityValue`: `!proData.isBeta()` → `!proData.getTuning()
     .valuesVictoryCities()` e `VICTORY_CITY_VALUE` → `proData.getTuning().victoryCityValue()`;
     aggiungere `proData` a `findEnemyCapitalsAndFactoriesValue` (package-private, firma libera).
  5. `ProPlusTuning` (in `ai/proplus/`) sovrascrive solo ciò che serve.
  `ProData` non è serializzato nei salvataggi (non è `GameDataComponent`) ⇒ nessun rischio save.
  Alternativa scartata: togliere `final` da `ProData` e sottoclassarlo — più invasivo (Lombok
  `@Getter` sui campi, semantica meno chiara).


### Step 2 — Pro+ diversa da Hard: ProTuning + "Propensione al rischio" (2026-11-06)

#### A) Refactoring neutro (classi Pro: solo struttura)
- Nuova `ai/pro/ProTuning` (default = valori originali: win% 95/75 Low Luck, 90/65 dadi normali;
  victory city valutate solo con `beta` e solo con Total Victory/Honorable Surrender/Projection of
  Power; valore VC 5).
- `ProData`: campo `tuning`, costruttore `ProData(beta, tuning)` (i vecchi usano `DEFAULT`); nuovi
  getter `getAttackWinPercentage()`/`getAttackMinWinPercentage()` = per default identici a
  `getWinPercentage()`/`getMinWinPercentage()`. Replicato anche il comportamento originale "prima di
  initialize valgono 95/75, con Low Luck i campi non vengono riscritti".
- `ProAi`: costruttore `protected ProAi(name, label, ProData)`.
- Punti d'uso passati alle soglie "di attacco" (solo pianificazione degli attacchi):
  `ProCombatMoveAi` (tutti tranne `canHoldAgainstCounterAttack`, che valuta la tenuta contro il
  contrattacco nemico = difesa), `ProTerritoryManager.removeTerritoriesThatCantBeConquered`
  (scarto bersagli; usato anche da `ProPoliticsAi` per le dichiarazioni di guerra),
  `ProTerritory.setBattleResult` (flag `currentlyWins`, letto solo dal combat move).
  Restano sulle soglie generali (= Hard anche per Pro+): `ProNonCombatMoveAi` (difesa),
  `ProPurchaseAi`, `ProScrambleAi`, `ProTransportUtils`, `ProSeaBlockerUtils`, `ProBidPlanner`,
  `ProOddsCalculator` (ramo solo-Beta). `ProRetreatAi` non usa le soglie (decide sul valore
  TUV-swing + valore territorio × win%).
- `ProTerritoryValueUtils.victoryCityValue` legge `tuning.valuesVictoryCities(beta)`,
  `tuning.hasVictoryCityWinCondition(props)`, `tuning.victoryCityValue()`.
- Prova di neutralità: `ProTuningTest` (default = valori originali, Hard/Hard Beta usano DEFAULT) +
  `HardNeutralityGoldenTest`: ripete la vera pianificazione degli attacchi tedeschi del round 1 su
  Global 1940 (simulazioni di battaglia reali con dadi a seed fisso, `SeededBattleCalculator` in
  test, unità ordinate in modo stabile perché gli id sono UUID casuali) e la confronta con
  `src/test/resources/proplus/hard-golden-global1940-germans.txt`, **generato sul codice prima del
  refactoring** (riprodotto identico in 3 esecuzioni). Tutti i test `ai.*` preesistenti invariati.

#### B) Tuning Pro+
- Victory city: formula di Hard Beta (`3 × victoryCity × 5` nel valore d'attacco, e nei valori di
  difesa/vicinato dove la Beta già la usa). **Attenzione**: con la condizione della Beta la formula
  vale 0 su Europe 1940 e Global 1940 (vittoria con "Triggered Victory", Honorable Surrender false).
  Pro+ quindi la attiva anche con `Triggered Victory` = true (`ProPlusTuning.hasVictoryCityWinCondition`).
  Non è attiva nessun'altra parte della Beta (`isBeta()` resta false).
- Rischio: `RiskLevel` 1 Prudente 90/65 · 2 Cauto 85/62 · 3 Equilibrato 80/60 (default) · 4 Audace
  72/52 · 5 Spericolato 65/45; Low Luck +5 su entrambi, max 95, tranne Prudente che con Low Luck
  usa le soglie di Hard 95/75 (corretto nello step 2bis: prima era 95/70).
  - "desiderata" = `attackWinPercentage`: win% che il combat move cerca di raggiungere assegnando
    unità (aggiunge unità finché l'attacco è sotto), soglia per `currentlyWins`, per aggiungere
    anfibi/strafing alleato, per togliere bombardieri/navi bloccanti da un attacco, controllo scramble.
  - "minima" = `attackMinWinPercentage`: sotto questa win% (con tutte le unità possibili) il bersaglio
    è scartato; con dadi normali scarta anche se non resta un'unità di terra (Hard non-Beta).
- Calibrare: modificare i numeri in `RiskLevel` (e il test `RiskLevelTest`). Per vedere l'effetto sui
  bersagli: `ProPlusTuningTest` scrive `game-core/build/proplus/proplus-<livello>.txt` da confrontare
  con il golden di Hard. Esempio (Global 1940, Germania round 1): Spericolato aggiunge "93 Sea Zone"
  (maxWin 53%) ai bersagli che Hard scarta; Prudente = stessi bersagli di Hard.

#### C) Pannello + persistenza
- Pulsante "Impostazioni Pro+" accanto a "Resource Modifiers" in `SetupPanel.layoutPlayerComponents`
  (schermata locale, PBEM, PBF; **non** nella schermata host di rete `ServerSetupPanel`). Apre un
  `JOptionPane` con un cursore per alleanza (`ProPlusSettings.configurableAlliances`: alleanze con
  almeno un giocatore non `optional`, altrimenti tutte quelle con giocatori visibili; Europe 1940 ⇒
  Allies, Axis). Pannello nascosto riservato al futuro cursore "Fantasia".
- Persistenza **nella partita**: proprietà costanti `GameProperties` `"Pro+ risk: <alleanza>"` =
  `Integer` 1..5. Solo tipi JDK ⇒ il salvataggio si apre nella TripleA ufficiale (che ignora le
  chiavi). Lette da `ProPlusTuning` a ogni `ProData.initialize` (ogni fase e simulazione).
  Test: `ProPlusSettingsTest.levelsSurviveSaveAndLoad`.
- Log: `[Pro+] Germans round 3, alliance Axis, risk 3 Equilibrato, attack win% desired 80 / minimum
  60 (normal dice)` alla prima fase Pro+ del turno (log AI).

#### Prestazioni (misurate in sandbox, 4 core, 1 sola partita per configurazione)
Europe 1940 2nd Ed. (XML reale), tutte le nazioni stessa AI, round 1-2, `ServerGame.runNextStep`
come `AiGameTest` (benchmark temporaneo, non committato):
Hard 90.6 s · Pro+ Prudente 95.4 s · Equilibrato 87.5 s · Spericolato 70.9 s (Germania: 36.9 / 39.2 /
34.9 / 26.6 s). Il costo extra di Pro+ (lettura proprietà + valore VC) è trascurabile; le differenze
sono dovute a dadi diversi e piani diversi (un solo campione, varianza alta: ±5% è rumore).

#### Note ambiente (sandbox Claude)
- JDK 25: i download Adoptium/GitHub releases sono bloccati dal proxy; funziona
  `apt-get install openjdk-25-jdk-headless` (Ubuntu 24.04, 25.0.4).
- Maven Central restituisce spesso 429: ripetere il comando Gradle (script con retry).


### Step 2bis — diario delle decisioni (2026-11-06)

- Correzione preliminare: `RiskLevel.PRUDENTE` con Low Luck = 95/75 (= Hard), gli altri +5 (max 95).
  `RiskLevelTest.prudenteEqualsHardAlsoWithLowLuck` confronta con `ProTuning.DEFAULT`.
- Diario attivo per **Pro+, Hard e Hard Beta** (costo basso, vedi prestazioni): `DiaryRecorder.attach`
  in `ProPlusAi` (costruttore), `PlayerTypes.PRO_AI` e `HeadedPlayerTypes` (Hard Beta). `ProAi` e
  `FastAi` non sono toccate; una `ProAi` creata altrove (test) non ha diario.
- Agganci nelle classi Pro (solo righe di registrazione, nessuna logica cambiata):
  `ProData` (campo `recorder`), `AbstractProAi` (phaseStart/phaseEnd in purchase/move/place),
  `ProCombatMoveAi` (14 righe), `ProPurchaseAi` (10 righe), `ProTerritoryValueUtils.victoryCityValue`
  reso `public` (letto dal diario per la quota VC).
- Neutralità: `HardNeutralityGoldenTest` invariato e verde; `ai.pro.DiaryNeutralityTest` esegue la
  vera pianificazione d'attacco + acquisto Pro+ (Global 1940, Germania, dadi a seed fisso) sullo
  stesso `GameData` tre volte: off, off, on ⇒ mosse e acquisti identici (off/off prova che il
  confronto è significativo). Il move/purchase delegate sono mock che registrano soltanto.
- Fatto verificato leggendo il codice (importante per lo step 3): la **priorità** con cui il combat
  move ordina i bersagli (`prioritizeAttackOptions`) usa produzione + obiettivi nazionali, capitale,
  TUV swing; **non** usa il valore victory city. Il valore VC di Pro+ entra in
  `ProTerritoryValueUtils.findTerritoryValues` (valori usati da movimento non di combattimento,
  difesa e piazzamento) e nel valore dei vicini dei neutrali. Il diario mostra entrambi i numeri.
  **Superato dallo step 2c** (la priorità ora usa le VC per Pro+).

### Step 2c — victory city nella priorità degli attacchi di Pro+ (2026-11-06)

#### Dove entrava il valore VC di Pro+ PRIMA dello step 2c (correzione del report dello step 2)
Il report dello step 2 diceva "le VC valgono 3×5 punti in più nel valore di attacco": vero per la
funzione `ProTerritoryValueUtils.findTerritoryAttackValue`, ma quella funzione **non ordina i
bersagli**. È usata solo per i neutrali (valore dei territori nemici vicini a un neutrale a valore
negativo, `ProCombatMoveAi.prioritizeAttackOptions`; valore dei neutrali vicini in `findLandValue`/
`findWaterValue`) e dal diario. Quindi le VC non influenzavano la scelta degli attacchi. Mappa:
- priorità bersagli (`ProCombatMoveAi.prioritizeAttackOptions`): **no** (produzione + obiettivi
  nazionali, capitale, TUV swing). Dallo step 2c: sì, solo Pro+.
- simulazione nella fase acquisti: è lo stesso `doCombatMove` con lo stesso `ProData`
  (`AbstractProAi` righe 163/258) ⇒ stessa regola della priorità.
- `findTerritoryValues` → `findLandValue`/`findWaterValue` (`ProTerritoryValueUtils` righe ~352 e
  ~446): +5 per VC (`victoryCityValue`) nel valore dei territori **nemici vicini** di ogni territorio.
  Usato da: non-combat (`ProNonCombatMoveAi` 138, 751, 1128: dove difendere/spostare unità),
  acquisti/piazzamento (`ProPurchaseAi` 222, 485, 706, 1281, 1548, 2164: valore strategico dei
  territori di piazzamento, nuove fabbriche), e nel combat move per decidere se un bersaglio "si può
  tenere" (`determineTerritoriesThatCanBeHeld`, `ProCombatMoveAi` ~850). Effetto indiretto: rende
  più preziose le zone vicine a VC nemiche, non il bersaglio VC stesso.
- scelta delle perdite (tenere un'unità di terra per conquistare): `ProCasualtyUtils.captureValue`
  conta già +5 per VC per **tutte** le AI (non dipende da `ProTuning`).
- ritirata (`ProRetreatAi.captureValue`): **nessuna VC**, né per Hard né per Pro+ (non toccato).

#### Modifica
- `ProTuning.attackPriorityVictoryCityWeight()` (default **0** ⇒ Hard/Hard Beta identiche).
- `ProTerritoryValueUtils.victoryCityAttackPriority(proData, t, canHold)` = peso × n° VC, ×0.25 se il
  bersaglio non si può tenere (le condizioni di vittoria contano le VC tenute per un round intero);
  0 se le VC non sono valutate (stesse condizioni di `victoryCityValue`).
- `ProCombatMoveAi.prioritizeAttackOptions`: priorità = (TUV swing + valore produzione + bonus VC) ×
  moltiplicatori (capitale ×5, vicino alla mia capitale ×3, neutrale ×0.1). Con bonus 0 si usa
  l'espressione originale (stessi float). Il controllo "postura difensiva" (priorità ≤ 8 a ≤ 3 dalla
  mia capitale ⇒ scarto) usa la priorità **senza** quota VC: una VC non scavalca la difesa. Il ritiro
  di attacchi per tenere la capitale (`removeAttacksUntilCapitalCanBeHeld`) continua finché la
  capitale regge; la quota VC cambia solo quale attacco viene tolto per primo (unità vicine alla
  capitale / priorità).
- Hook `ProDecisionRecorder.attackPriority(proData, patd, victoryCityPart)`; diario: "priorita' X
  (quota VC Y)" in eseguiti/scartati/obiettivi, JSON `priorita_vc`.
- `ProPlusTuning.ATTACK_PRIORITY_VICTORY_CITY_WEIGHT = 10`. Motivo: un bersaglio di terra tenibile di
  produzione P vale 3·P (6·P se vuoto, ×2 con fabbrica) ⇒ 10 ≈ 3 PU di produzione: una VC supera un
  non-VC di produzione/TUV simili (Europe 1940: Novgorod, Volgograd, Polonia, Egitto, Ontario sono
  VC da 2 PU) ma non un bersaglio chiaramente più ricco (Western Germany 5 PU + fabbrica: 30) né una
  capitale nemica (×5: ≥ 60). Da calibrare con le partite.

#### Test
- `ai.pro.HardPriorityGoldenTest` + `proplus/hard-golden-priority-global1940.txt`: classifica delle
  priorità (territorio, valore, ordine) e scarti in classifica di Hard, Global 1940 round 1 per
  Germania/Italia/Gran Bretagna, **generato sul codice prima dello step 2c** (3 esecuzioni identiche).
  Mosse/acquisti non inclusi: con id unità UUID casuali cambiano tra due caricamenti della stessa
  mappa anche a codice invariato (verificato); il confronto a piano completo resta
  `DiaryNeutralityTest` (stessa `GameData`).
- `ai.pro.VictoryCityPriorityTest`: Global 1940 Germania round 1, Yugoslavia resa VC; Hard la lascia
  dietro Normandy Bordeaux, Pro+ (Prudente = soglie Hard) la mette davanti; France (capitale) resta
  prima per entrambe. Valori del bonus: Hard 0, Pro+ 10 / 2.5.
- `DiaryNeutralityTest` (on/off invariato, ora con il peso VC attivo) + controllo "(quota VC ".


#### Prova Europe 1940 (sandbox, 3 round, tutte le nazioni Pro+ Equilibrato)
Metodo: partita reale con Pro+ step 2c; a ogni turno, prima degli acquisti, il combat move è
ripianificato due volte sulla stessa copia dello stato con dadi di simulazione fissi: peso 0 (=
step 2bis) e peso 10 (= step 2c). Banco temporaneo (non committato, `EuropeVcBench` in
smoke-testing con XML reale), 234 s. Differenze:
- R1 Germania: France (capitale VC) prima in entrambi, priorità 337 di cui VC 50; piano uguale.
- R1 Italia: Egypt (VC, non tenibile: +2.5) sale dal 3° al 2° posto; piano uguale (non attaccata).
- R2 Russia: Poland (VC tedesca, non tenibile) sale dal 2° al 1° posto; piano uguale.
- R2 Italia: Egypt dal 3° al 2°; **piano diverso**: con le VC aggiunge l'attacco ad Alexandria
  (effetto indiretto dell'ordine sull'assegnazione delle unità), Egypt resta non attaccata.
- R3 Germania: Poland (riconquista, tenibile, vicino alla capitale ⇒ VC 10×3 = 30 su 56.5) già
  prima; Novgorod ed Egypt restano negative anche con la VC ⇒ scartate. Piano uguale.
- Americani, Britannici: nessun bersaglio VC raggiungibile, nessun cambio.
Giudizio: nei primi 3 round l'effetto è piccolo (1 piano cambiato su 15 turni). Motivo: le VC
non capitali raggiungibili presto (Egypt, Poland, Novgorod) quasi sempre "non tenibili" ⇒ bonus
2.5, e le capitali erano già prime. Leve per un effetto più forte: alzare il peso o il fattore 0.25.

### Step 2d — il filtro "con le unità assegnate non conviene" e il rischio (2026-11-06)

#### Diagnosi
Il messaggio `units_not_worth` viene da `ProCombatMoveAi.determineUnitsToAttackWith`, ciclo
"Determine if all attacks are worth it" (dopo l'assegnazione delle unità). Per ogni attacco
pianificato (strafing escluso) Hard lo scarta se vale UNA di queste condizioni (a ogni giro toglie
l'ultimo in classifica che fallisce, poi riassegna le unità e ricontrolla):
1. `capturesTooRarely`: win% < minima, oppure (dadi normali, non Beta) in media non sopravvive
   un'unità di terra (`units_win_rarely` / `units_no_land_unit`). Solo questa usa il rischio.
2. neutrale non tenibile (`units_neutral_cant_hold`).
3. valore < 0 (`units_negative_value`): `1 + TUV battaglia + valore territorio × win% − 2/3 ×
   TUV del contrattacco nemico`. Valore territorio = `(1 + terra − anfibio non tenibile + fabbrica
   + tenibile×(…)) × produzione + capitale`: **non contiene le victory city** (il peso VC dello
   step 2c entra solo nella priorità). Contrattacco: `canHoldAgainstCounterAttack` con le unità
   superstiti senza aerei contro il massimo nemico.
Il cursore di rischio non tocca la condizione 3, che è quella che scattava nei casi di Matteo.
Numeri (banco Europe 1940, Asse Spericolato; R1 Germania è lo stato iniziale, uguale alla partita
di Matteo):
- Normandy Bordeaux R1: win 78% (Matteo 76%), TUV battaglia −4.8, territorio 6×0.78, contrattacco
  vince 100% (TUV +5.4) ⇒ valore −2.6.
- 110 Sea Zone R1: win 68% (Matteo 67%), TUV +7.7, contrattacco vince 100% (TUV +13.2) ⇒ −0.1.
- Egypt Italia R1 (seed 1, come Matteo 77-79%): win 77%, anfibio non tenibile ⇒ territorio 2
  (VC = 0), TUV +1.3, contrattacco vince 100% (TUV +8.8) ⇒ −2.1. R2: win 100%, TUV +0.1,
  contrattacco +5.1 ⇒ −0.3. La priorità alta (13.1 con quota VC 10 per Matteo) non conta qui.
Secondo filtro che ignora le VC: `removeTerritoriesWhereTransportsAreExposed` (sbarco tolto se
0.75 × TUV nemico contro i trasporti > TUV battaglia + produzione); nel diario prima era
"verifiche finali", ora `transports_exposed` con i numeri.

#### Modifica (solo Pro+, Hard identica: default `Optional.empty()`)
- `ProAttackWorth` (record con i numeri del controllo), `ProTuning.keepsAttackNotWorthIt`,
  `ProTuning.keepsLandingWithExposedTransports`, hook diario `attackWorth`/`attackUnitsCleared`,
  `ProNationalObjectiveUtils.stake` (obiettivi nazionali anche fuori Beta).
- `ProPlusTuning`, mai a Prudente, mai neutrali, mai sotto la win% desiderata, solo per attacchi
  che Hard scarta per la sola condizione 3:
  - regola rischio: l'attacco prende qualcosa (territorio con valore > 0, o battaglia navale con TUV
    > 0) e `1 + TUV + territorio × win% − peso × contrattacco ≥ −tolleranza`;
  - regola VC/obiettivo: territorio nemico con VC, o con produzione e obiettivo nazionale in gioco;
    win% ≥ max(75, desiderata); TUV perso atteso (contrattacco − TUV battaglia) ≤ limite. Vale anche
    per i trasporti esposti (costo = 0.75 × TUV nemico − valore sbarco).
- `RiskLevel` (peso contrattacco / tolleranza / limite TUV regola VC):
  Prudente 2/3 / 0 / off (= Hard) · Cauto 0.6 / 0.5 / 4 · Equilibrato 0.55 / 1 / 8 ·
  Audace 0.45 / 2 / 12 · Spericolato 0.4 / 3 / 16. Motivo: Hard conta 2/3 del contrattacco; con più
  rischio l'AI scommette che il nemico non contrattacchi a pieno (peso giù) e accetta scambi
  leggermente negativi (tolleranza in TUV, ordine di grandezza dei contrattacchi visti: 4-15 TUV).
  Le VC non hanno valore nel controllo: il limite TUV è il "prezzo" accettato per togliere VC +
  produzione (Egypt: 2 PU/turno + VC + obiettivo italiano). Scambi su terre senza produzione
  (Alexandria, Vyborg) restano scartati: nella prima versione la regola li teneva tutti.
- Diario: motivi distinti con numeri (vedi sezione diario), "tenuto da Pro+" negli eseguiti.
  Correzioni: la voce "upgrade" degli acquisti ora dice "1 carro al posto di 1 artiglieria" (prima
  "1 carro, -1 artiglieria"); riga "Tempo AI" doppia = era quella della **Francia del round
  precedente** (0 PU ⇒ niente fase piazzamento ⇒ il turno si chiudeva solo al turno successivo,
  sotto il blocco dell'Italia): ora `GameDiary.turnStarted` chiude il turno rimasto aperto di
  un'altra nazione quando ne inizia una nuova.

#### Test
- `NotWorthAttackRuleTest` (regole per livello, Hard/Prudente mai), `RiskLevelTest` (mappatura
  monotona, Prudente = Hard), `ItalianTest`, `DiaryRecorderTest.aTurnWithoutPlace...`.
- Golden `HardNeutralityGoldenTest`, `HardPriorityGoldenTest`, `DiaryNeutralityTest` invariati e
  verdi (258 test `ai.*` verdi).

#### Prova Europe 1940 (sandbox, banco temporaneo non committato, 4 partite con dadi di gioco
seed 1-4, Asse Spericolato / Alleati Equilibrato; a ogni turno di Germania e Italia il combat move
è ripianificato sulla stessa copia con dadi di simulazione fissi: "prima" = step 2c, "dopo" = 2d)
- Germania R1 (stesso stato in tutti i seed): + Normandy Bordeaux (tenuta per rischio, valore Pro+
  −1); in 2 seed + Southern France, ma 110 Sea Zone esce (le unità vanno a Normandy, la 110 scende
  a 64% < 65%); in 1 seed (s4) + 110 SZ e 91 SZ.
- Italia: Egypt aggiunto in s2 R1, s2 R2, s4 R1; in s1 R1 Egypt resta scartato da un'altra verifica
  finale non ancora tracciata nel diario ("final_checks" generico, non trasporti esposti).
  Effetti collaterali visti: talvolta escono Algeria/Malta/Gibraltar/Cyprus (unità spostate su
  Egypt o su attacchi tenuti), entra Trans-Jordan/Syria.
- R2-R3 Germania quasi sempre uguale; 11 piani diversi su 24 turni Asse.
Giudizio: il cursore ora incide sul controllo finale; l'effetto è concentrato su R1 e sull'Egitto.
Da verificare in partita: perdite reali degli attacchi tenuti (Normandy contrattaccata al 100%).

### Step 3a — stato maggiore e piani per alleanza (2026-11-07)

Vedi "Stato maggiore e piani" per il funzionamento. Modifiche alle classi Pro (solo struttura,
default = valori di prima): `ProTuning` (+ `targetAttackWinPercentage`,
`targetAttackMinWinPercentage`, `attackWinPercentageCeiling`, `attackPriorityPlanBonus`),
`ProData` (+ getter per bersaglio e ceiling), `ProCombatMoveAi` (soglie per bersaglio,
`belowAttackTarget`, bonus piano nella priorità), `ProTerritory`, `ProTerritoryManager`,
`ProDecisionRecorder.attackPriority(+planPart)`.

#### Test
- Neutralità Hard: `HardNeutralityGoldenTest`, `HardPriorityGoldenTest`, `DiaryNeutralityTest`
  invariati e verdi (282 test `ai.*`). `DiaryNeutralityTest` ora anche con piano A: decisioni
  identiche diario on/off + contenuto del diario.
- `StrategyTuningTest`: soglie per fronte, ceiling, **Prudente + piano N = Hard** (soglie per ogni
  territorio, bonus 0, regole "non conviene" spente), regola obiettivo del piano col livello del
  fronte, senza file = step 2d.
- `strategia.StrategiaFileTest` (schema completo, modificatori, nomi validi su Global 1940; verificati
  a mano anche sull'XML reale Europe 1940), `strategia.StatoMaggioreTest` (fissato una volta,
  salvataggio/caricamento, rischio effettivo e limiti 1..5, obiettivi per nazione e flotta).
- `ProPlusSettingsDialogTest` (tendina piano, scrittura, piano fissato non modificabile). Pannello
  verificato con screenshot sotto Xvfb a scala 150% e 200% (schermo 1280x800): pulsanti visibili,
  contenuto scorrevole, nessuna barra orizzontale.
- Nota: il peso VC di Pro+ resta anche con Prudente + N ⇒ la **priorità** dei bersagli VC resta
  diversa da Hard (come dallo step 2c); soglie e regole sono quelle di Hard.

#### Prova Europe 1940 (sandbox, banco temporaneo non committato)
Partita reale XML Europe 1940 2nd Ed., tutte le nazioni Pro+ Equilibrato, piani Automatico (A / 1),
4 round. A ogni turno (prima degli acquisti) il combat move è ripianificato sulla stessa copia con
dadi di simulazione fissi per: "2d" (nessun file = step 2d) e ogni piano dell'alleanza.
- Stato salvato a fine prova: Axis `{"piano":"A","round_inizio":1,"storico":[]}`, Allies piano 1.
- Prestazioni: nessun costo misurabile (stesse durate tra 2d e piani, variazioni dentro il rumore);
  partita reale 24-35 s per round.
- R1 Germania (il turno con più scelte): differenze forti.
  - 2d: France 90% (16 unità), Normandy 97%, 110 SZ 100%, 91 SZ, 106 SZ, Southern France, Yugoslavia.
  - A Barbarossa: France 73% con 14 unità, aggiunge 111 SZ (flotta UK, 67%), 110 SZ 95%.
  - B/C Sea Lion: 4 zone di mare con flotta UK (111 SZ 53%), France 88%.
  - D: France 72%, 111 SZ 99%.
  - N: = 2d tranne Normandy Bordeaux (nello step 2d tenuta dalla regola VC/obiettivo nazionale,
    con N non è obiettivo).
  **Problema**: con Ovest +1 (Audace, desiderata 72%) l'AI mette su France solo le unità per
  arrivare al 72% e usa il resto altrove: l'obiettivo principale del piano diventa più rischioso
  (73% contro 90% della 2d). È l'effetto diretto di "rischio +1 sul fronte" applicato anche agli
  obiettivi; da decidere nello step successivo (es. soglia desiderata degli obiettivi non sotto
  quella del cursore).
- R1 Italia: B/C (Med −1) tolgono Alexandria e Malta; D toglie Alexandria/Malta e marca Greece
  obiettivo. R2 Italia con D: aggiunge Egypt (obiettivo, 100%).
- R2-R4: i bersagli raggiungibili sono pochi e quasi tutti vinti al 95-100% ⇒ i piani cambiano
  solo le soglie, quasi mai l'elenco (R3 Italia Novgorod obiettivo con A/C, R4 Germania
  Novgorod/Ukraine obiettivi con A/C: stessi attacchi).
- Alleati: effetto quasi nullo in combattimento nei round 1-4. Americani: nessun attacco
  possibile R1-R3; R1 Gran Bretagna con piano 2: Tobruk (obiettivo, 86%) e Italian Somaliland al
  posto di Ethiopia/96 SZ. Il piano 1 conta dal R4 (obiettivi sbarco) ma gli sbarchi richiedono
  acquisti e movimenti preparatori che il piano non guida ancora.
- Sea Lion (B) non ha fasi dopo il R3 ⇒ dal R4 "fase nessuna" (tutti 0, nessun obiettivo).

### Step 3b — acquisti, piazzamento e ammassamento guidati dal piano (2026-11-07)

Vedi "Logistica del piano" per il funzionamento. Correzioni dallo step 3a: soglia desiderata degli
obiettivi ≥ livello base (Barbarossa R1, Equilibrato, Ovest +1: France minima 52, desiderata 80);
Sea Lion R4+ = Barbarossa R3+. Modifiche alle classi Pro (solo agganci, default = Hard):
`ProTuning` (+ `purchaseOrders`, `stagingOrders`), `ProDecisionRecorder` (+ `purchaseOrders`,
`staging`), `ProPurchaseAi` (passo `plan` dopo `defend_land`), `ProNonCombatMoveAi` (bonus ai
valori + hook diario), `ProResourceTracker.getRemaining`. Nuove: `ProPurchaseOrders`,
`ProStagingOrders`, `ProPlanPurchase`, `ProStaging`.

#### Test
- `PlanLogisticsTest` (Global 1940 rinominata Europe, Germania R1, dadi fissi): Hard e piano N senza
  ordini; N compra come "nessun file"; Barbarossa rispetta il mix (entro un'unità per categoria),
  piazza in Germany; Sea Lion compra 2 trasporti + 1 cacciatorpediniere e li piazza in mare;
  bonus di ammassamento (1, 1/2, 1/3 della scala); non-combat con piano A: mosse identiche diario
  on/off, più unità finiscono in Poland/Slovakia Hungary/Romania che con N; testo del diario.
- `StrategyTuningTest` (desiderata obiettivi, flotta), `StrategiaFileTest` (logistica, Sea Lion R4+,
  mix ≤ 100%, categorie note, unità esistenti in Global 1940, file malformati).
- Golden Hard (`HardNeutralityGoldenTest`, `HardPriorityGoldenTest`) invariati e verdi;
  `DiaryNeutralityTest` verde (France ora 80/52). CI locale: `:game-core:test :ai:test
  :game-headed:test` verdi tranne `ContentDownloaderIntegrationTest` (rete assente in sandbox).
- Instabilità osservata 1 volta su 6 esecuzioni: `DiaryNeutralityTest.decisionsAreTheSame...` ha
  fallito il controllo preliminare "off = off" (stesso insieme di mosse, ordine diverso) nel caso
  senza piano, che lo step 3b non tocca. Non riprodotta in 5 esecuzioni successive (da sola e con
  tutta la suite). Probabile ordine di iterazione su oggetti con hash di identità: da indagare se
  ricompare in CI.

#### Prova Europe 1940 (sandbox, banco temporaneo non committato, XML reale, tutte le nazioni
Pro+ Equilibrato, 6 round, dadi di gioco seed 1; partite A/1, B/2, N/3)
- France R1 (A): 86% con desiderata 80 (step 3a 73%, step 2d 90%). Con B: 92%.
- Germania, unità di terra a Est a fine round (A / B / N): R1 16/10/20, R2 34/34/32,
  R3 65/39/57, R4 80/39/63, R6 72/77/83. Barbarossa ammassa prima (R2: 54 unità su 55 mosse si
  avvicinano a Poland/Slovakia Hungary/Romania, distanza media 2.8 → 0.9); B a Ovest R1-3 (Holland
  Belgium 18-23 unità) poi a Est dal R4.
- Acquisti tedeschi: A R1-3 ~35/25/30/10 (es. R2: 5 fant., 6 art., 2 carri, 1 mech, 1 caccia);
  B R1 2 trasporti + 1 cacciatorpediniere + fanteria/artiglieria, R2-3 con 1 caccia/turno.
- Trasporti tedeschi (B): prima versione piazzati in 112 SZ e affondati nel turno britannico del
  R1 ⇒ correzione: tra zone tutte attaccabili si sceglie la meno esposta (114 SZ, Baltico) e il
  diario lo segnala ("! navi del piano in una zona attaccabile"). Seconda prova: 3 trasporti a fine
  R1, in 110 SZ al R2, ma lo sbarco nel Regno Unito ha win% max 0% in R2-R3 (UK difeso) ⇒ Sea
  Lion prepara ma non sbarca; trasporti persi entro il R6.
- USA: fino all'entrata in guerra le zone verso Gibilterra/Regno Unito sono vietate dalle regole di
  neutralità della mappa (`movementRestrictionTerritories`) ⇒ ammassamento "lontano", nessun
  effetto. Flotta USA a 91 SZ dal R4 (piano 2) / R5 (piano 1), in 104/110 SZ al R6 (piano 1).
  La difesa urgente di Hard prende 18-26 PU su 35 ai R2-R3 (territori USA "minacciati") ⇒ il mix
  navale vale su 9-17 PU: 1 cacciatorpediniere + 1 trasporto per turno al massimo.
- URSS: mix 65/35 rispettato; ammassamento verso Mosca debole (molte unità restano/vanno al fronte
  per la difesa di Hard: "allontanate").
- Capitali: Germania a 1 unità a fine R3 in B (riserve spinte verso Holland Belgium e Polonia; in
  N anche Hard scende a 3 al R1). Nessuna caduta di capitale in 6 round in nessuna partita.

### Step 3b-bis — guarnigione capitale, quota del piano, dati Sea Lion (2026-11-07)

Vedi "Guarnigione della capitale e quota del piano". Classi Pro toccate (solo agganci, default =
Hard): `ProTuning` (+ `capitalGuardThreshold`), `ProPurchaseOrders` (+ `minimumShare`,
`DefenseShare`), `ProStagingOrders` (+ `air`, `AirResult`), `ProDecisionRecorder` (+ 3 hook),
`ProPurchaseAi`, `ProNonCombatMoveAi`, `ProResourceTracker` (+ `reserve/release`). Nuova
`ProCapitalGuard`. Dati: USA quota 70% (piani 1 e 2), UK 40% (piano 1); Sea Lion R1 3 trasporti +
scorta nel Baltico (114/113), R2 2 trasporti + mix aerei 40/fanteria 35/artiglieria 25, aerei
nell'ammassamento B (Germania R1-3) e D (Italia).

#### Test
- `CapitalGuardTest` (trattenute prima, poi riportate, capitale persa comunque = nessuna modifica,
  nessuna minaccia, riga del diario), `PlanShareTest` (capitale a rischio oltre il tetto; altrimenti
  difesa nel tetto; senza quota e Hard nessun ramo nuovo — confronto delle unità impossibile:
  `ProPurchaseUtils.randomizePurchaseOption` usa `Math.random`), `PlanLogisticsTest` (Sea Lion R1/R2,
  aerei B sì / A no), `StrategiaFileTest` (quote, aerei, scorta, quota fuori 0-100 rifiutata).
- Golden Hard e `DiaryNeutralityTest` invariati e verdi: 310 test `ai.*` + `:ai:test` verdi.

#### Banco Europe 1940 (1 partita, 3 round, dadi seed 1, tutti Pro+ Equilibrato, Asse B / Alleati 1; 112 s)
- Capitale tedesca: R1 rischio 100% → 25% (5 fanterie trattenute); R2 0% con 0 unità, R3 0% con 3:
  nessun nemico in guerra può arrivarci (la stima non conta l'URSS finché non è in guerra).
- USA: R1 quota 70%, ma Central United States a rischio 100% (fabbrica) ⇒ difesa senza tetto 12 PU,
  al piano 23/35 (66%); R2 35/35, R3 59/59 al piano. UK R1 20/29 (69%), R2-3 100%.
- Trasporti tedeschi: 4 a fine R1 (1 iniziale + 3), 6 a fine R2, tutti fermi in 114 Sea Zone;
  distrutti dall'URSS (1 caccia + 1 tattico) al R3. Da 114 SZ il Regno Unito è fuori portata (3 zone):
  win% su United Kingdom R1 0%, R2 0%, R3 non candidato; R4 non misurato (tetto 3 round).
  Problema: la "zona più sicura del Baltico" è una trappola per Sea Lion; l'ammassamento navale
  (scala mare 1-2.5) non li porta verso 112 SZ.
- Aerei (B): R1 12 su 12 verso Western Germany; R2 8 aerei finiti a Libya/Tobruk ("allontanati"):
  la scelta per valore aereo di Hard (attacchi possibili nel Mediterraneo) supera il bonus quando la
  raccolta più vicina (Holland Belgium appena presa) non è sicura. Da rivedere.

### Step 3b-ter — correzioni dalla partita di Matteo (7 round, Asse A Spericolato, Alleati 1) (2026-11-07)

Nota: nei commit e nei commenti del codice di quel giorno questo step si chiama ancora "step 3c"
(rinominato su richiesta di Matteo; lo step 3c è quello sotto).

Vedi "Politica, linea del fronte, presidi, imbarco, obiettivi critici". Classi Pro toccate (solo
agganci, default = Hard): `ProTuning` (+ `warDecision`, `minimumGarrisons`), `ProPoliticsAi`,
`ProStagingOrders` (+ `weights`), `ProStaging`, `ProNonCombatMoveAi` (pesi aerei, presidi),
`ProCapitalGuard` (+ `minimumGarrisons`), `ProDecisionRecorder` (+ 2 hook). Nuove: `ProWarDecision`,
`proplus/Staging`. Barbarossa: logistica tedesca divisa in R1-2 (preparazione, punti fissi), R3 e R4+
(linea del fronte Est peso 80 + coste della Manica peso 20, presidio 2 su Normandy Bordeaux,
Holland Belgium, Denmark); stessi ordini per B R4+ e C R3+.

#### Test
- `PlanStep3cTest` (guerra vietata/dichiarata/rinviata, Hard e N invariati; Francia ≥ 80 con
  Spericolato; linea del fronte e pesi; ripiego prima della guerra; Italia oltremare con imbarco e
  trasporto, anche in guerra con l'URSS), `StrategiaFileTest.ordersOfStep3c` +
  dichiarazione senza `dal_round` rifiutata; `StrategyTuningTest` aggiornato (Francia critica).
- Golden Hard, `DiaryNeutralityTest`: verdi (318 test `ai.*` + `:ai:test`).
- Spotless: il passo `expandwildcardimports` fallisce con un errore interno di Java-Parser su
  `CapitalGuardTest` (file invariato e già formattato); formattazione applicata al resto.

#### Banco Europe 1940 (1 partita, 4 round, dadi seed 1, tutti Pro+ Equilibrato, Asse A / Alleati 1; 157 s)
- Politica: R1-R2 "vietata prima del round 3"; R3 dichiarata (116 TUV in Poland/Slovakia
  Hungary/Romania contro 61). Germania-URSS in pace fino al turno tedesco del R3.
- Quote: Germania 100% al piano R1-R4 (nessuna difesa urgente); Italia 100%. USA: Central United
  States risulta a rischio 100% (fabbrica) ⇒ difesa senza tetto 12/15/25 PU ai R1-R3 (al piano
  66/57/29%), R4 100%: rischio probabilmente sovrastimato dalla stima del massimo attacco di Hard
  (da verificare). UK: Quebec 100% al R1-R2.
- Raccolta tedesca R3/R4 sulla linea del fronte (R4: Belarus, Karelia, Baltic States, Vyborg,
  Bessarabia, Western Ukraine + Manica): R4 88 unità mosse, 66 avvicinate, 11 allontanate (Matteo R7:
  56 su 82 allontanate). Presidi: Normandy 0→2, Denmark 0→2 al R3 e al R4, Holland Belgium 3.
- Italia: trasporto obbligato in più ogni turno R1-R2 (3 → 5 trasporti), unità in Africa: R1 8,
  R2 6 (Egitto 3, Alexandria 2), R4 8 (Egypt 4, Tobruk 3, Tunisia 1). Al R3 l'imbarco era sparito
  (la via di terra attraverso l'URSS in guerra contava come "raggiungibile"): corretto dopo il banco
  (solo terre proprie/alleate) e coperto da test, non ripetuto nel banco.
- Russi: linea del fronte formata dal R3; al R4 32 unità su 49 "allontanate" dalla linea (la difesa
  di Hard le ritira verso l'interno): da valutare.

### Step 3c — difesa solo su minaccia reale + avanzamento del piano e lettura del nemico (2026-11-07)

Vedi "Minaccia reale" e "Avanzamento del piano e lettura del nemico". Classi Pro toccate (solo
agganci, default = Hard): `ProTuning` (+ `realEnemies`, `garrisonNeeded`), `ProTerritoryManager`
(filtro in `findEnemyAttackOptions`, + `populateEnemyAttackOptionsOfEveryEnemy`), `ProPurchaseAi`
(`reportRealThreatDefense`, solo diario), `ProNonCombatMoveAi` (presidi condizionati),
`ProCapitalGuard` (`Result.threat`, `GarrisonResult.threat`), `ProDecisionRecorder` (+ 2 hook). Nuove:
`ProThreat`, `proplus/MinacciaReale`, `strategia/Valutazione`, banco `ProPlusBenchTest`. Dati: tappe e
firme di tutti i piani, B Sea Lion `sperimentale`. Rinominato lo step precedente "3c" → "3b-ter"
(CLAUDE.md e commenti; i nomi `PlanStep3cTest`/`ordersOfStep3c` restano).

#### Test
- `RealThreatTest`: USA R1 senza britannici/russi tra i nemici reali (Germania sì, "regole della
  mappa"); causa: con Hard le unità britanniche attaccano Central United States; Washington (Eastern
  United States) e Central United States senza acquisti di difesa ai R1-R3; Manica senza trasporti
  alleati ⇒ 3 presidi non necessari; con il trasporto UK di 109 SZ ⇒ presidio di Denmark con minaccia
  "British in guerra" (Normandy no: 110 SZ ha navi tedesche); Germania R1 Barbarossa senza URSS, R2 con
  URSS ("guerra prevista dal piano dal round 3") nella stima degli attacchi su Berlino.
- `ValutazioneTest` (9): tappe nel file, B sperimentale e mai "Automatico", file malformati, rampa,
  avanzamento in tempo/in ritardo/raggiunta (resta raggiunta), una voce per round per alleanza, tappa
  già alleata a inizio partita raggiunta solo se ripresa, lettura con inerzia (Sea Lion sale coi
  trasporti tedeschi), piano reale avversario, acquisti dalla cronologia.
- Golden Hard, `DiaryNeutralityTest`, tutti i test `ai.*` + `:ai:test` + `:game-headed:test` verdi.

#### Banco Europe 1940 (4 round, dadi seed 1, tutti Pro+ Equilibrato; A/1 136 s, D/2 123 s)
PU in difesa (`defend_land`) per nazione, R1/R2/R3/R4, nuova vs build precedente (stessi dadi di
gioco; le simulazioni dell'AI sono casuali, quindi le partite divergono dopo pochi turni):
- A/1: USA 0/0/0/0 vs 13/7/9/0 (al piano 30/30/53/56 vs 19/23/23/56); UK 0/13/0/0 vs 9/10/0/0
  (R2: minaccia reale, Asse in guerra); Germania 0 vs 9/0/0/0; URSS 0/6/9/0 vs 3/6/20/0; Italia
  0/0/0/21 vs 0/0/0/6.
- D/2: USA 0/0/0/0 vs 12/10/12/0; UK 0 vs 9/9/0/0; Germania 7/0/0/0 vs 0; URSS 0/6/6/9 vs
  10/7/0/9; Italia 0.
- "PU risparmiati" (stima): R1 Germania 15, USA 15, UK 9; UK 9 al R2 in D/2; poi 0 (dal R2-R3 la
  stima di Hard senza filtro non trova più territori in pericolo solo per nazioni non in guerra).
  Prima versione con il calcolatore di battaglie: tolta perché consumava i dadi della simulazione
  dell'AI (la Action ha fallito su `DiaryNeutralityTest` "replay without diary is reproducible");
  ora usa `ProBattleUtils.estimateStrengthDifference` (> 55 = "probabile conquista" di Hard).
- Presidi Manica: R3 3 non necessari, R4 tenuti (sbarco possibile). Berlino R2 (URSS contata):
  rischio 0% (nessuna unità sovietica arriva in un turno).
- Avanzamento: Asse IN LINEA in entrambe (A: France raggiunta al R2, Egypt R4; D: Egypt e Gibraltar
  R2); Alleati IN RITARDO dal R3 per reddito in calo da 2 round (105→99→97, 105→96→94).
- Lettura (prob. del piano reale): A/1 Alleati leggono A 45/62/59/58% (>50% dal R2); Asse legge 1
  27/46/56/61% (>50% dal R3). D/2 Alleati leggono D 43/28/29/18% (mai >50%; A in testa dal R2);
  Asse legge 2 46/32/24/21% (mai; 1 al 56-61% dal R3). La lettura dell'Asse è **identica** nelle
  due partite: gli indizi degli Alleati non distinguono i piani.
- Indizi che mancano: (Asse) gli acquisti navali USA sono uguali nei piani 1 e 2 e prima della
  guerra la flotta USA non può entrare nelle zone di Gibilterra/Regno Unito ⇒ servono indizi su dove
  vengono piazzate/ammassate le navi USA (101-106 SZ verso nord o verso sud) e sugli acquisti UK in
  Egitto/Sud Africa; (Alleati) "unità/aerei tedeschi in Italia/Africa" oscilla (aerei che atterrano
  e ripartono) e la quota TUV dell'Asse nel Mediterraneo crolla quando l'Italia perde unità ⇒ servono
  indizi stabili (unità di terra tedesche in Africa, trasporti italiani carichi, acquisti italiani).

### Step AUTOPLAY — partite AI vs AI automatiche in CI (2026-11-07)

Vedi "Partita headless AI vs AI" (runner) e "Autoplay in CI". Nessuna classe di gioco toccata
(nuovo modulo `:proplus-autoplay`, 2 righe in `settings.gradle.kts`, job `autoplay` in
`proplus-release.yml`, attesa del mock server in `proplus/ci/test-aggiorna.ps1`; `aggiorna.ps1` e
`avvia.bat` invariati).
- Verifica locale (sandbox, 4 core): 1 partita Pro+ A/1, 2 round, seme 1: 47 s, riepilogo corretto
  (Francia caduta al R2, VC Asse 3→4, lettura Alleati R2 = A 48% corretta); Hard vs Hard 1 round 37 s;
  confronto con una cartella vuota ⇒ "FALLITA".

- Prima run in CI (run 42381039087, commit 93ba1fa, tutto verde): release 8 min 30 s, autoplay 7 min
  20 s (prepare 3 min, 6 partite in parallelo da 8 round: 2 min 36 s - 3 min 51 s di partita, ~20 s per
  round; publish 19 s). Nessuna vittoria entro 8 round; VC R8 Asse/Alleati: A/1 7/4, A/2 5/6, D/1 6/5,
  D/2 4/7, C/1 6/5, Hard 6/5. Lettura: gli Alleati leggono bene A (>50% dal R3-R4) e D tardi (dal R6-R7);
  l'Asse legge 1 bene ma confonde 2 con 1 fino al R7 (A/2) o sempre (D/2), come già visto nello step 3c.
  Asse in A/1 spende in difesa quasi quanto per il piano (292 vs 297 PU): da guardare.

### Step 3c-bis — lettura del nemico cumulata + due anomalie tattiche + autoplay 12 partite (2026-11-07)

Vedi "Evidenza cumulata e indizi nuovi" e "Autoplay in CI". Classi Pro toccate (solo agganci, default =
Hard): `ProTuning` (+2 metodi), `ProCombatMoveAi` (2 punti). Pro+: `ProPlusTuning`, `Valutazione`,
`Strategia.Firma` (+`altrove`, `contro`, 3 tipi, classe `trasporti_carichi`), `DiaryRecorder` (esito
degli sbarchi), `Italian` (+`amphibious_strafe`), JSON della strategia (firme). Autoplay: `Monitor`,
`Riepilogo`, `RiepilogoGenerale`, `AutoplayOptions` (12 round), workflow (12 round, 2 semi).

#### Anomalie dell'autoplay di 8bfb575 (partita A/2, round 8, USA)
- **a) Normandy Bordeaux a 0%** (12 unità contro 15, 6 unità di terra perse): era uno **strafe** di
  Hard (`ProTerritoryManager.removeTerritoriesThatCantBeConquered`): per un territorio con fabbrica
  che non posso conquistare ma che un alleato (UK, che gioca dopo) può prendere, Hard attacca "per
  logorare" e sostituisce la win% del bersaglio con quella dell'alleato dopo lo strafe (100% ⇒ "max
  possibile 100%" nel diario); gli strafe sono esenti da tutti i controlli successivi (`allAttacksSucceed`,
  controllo "conviene", trasporti esposti). La stima dello strafe (`callBattleCalcWithRetreatAir`) fa
  ritirare solo gli aerei: con unità sbarcate (che non possono ritirarsi) l'attacco combatte fino alla
  fine. Pro+: `dropsAmphibiousStrafe` ⇒ scartato se la win% con le unità assegnate è sotto la soglia
  minima del livello effettivo del bersaglio (`getAttackMinWinPercentage(t)`), motivo
  `amphibious_strafe` nel diario. Hard: invariata.
- **b) Northern Italy 100% → "SCONFITTA" con 0 difensori** (e Sicily 100% → "RITIRATA"): errore del
  **gioco** (di Hard), non del diario. I due sbarchi scaricavano da 95 Sea Zone, confinante con
  Southern Italy (aeroporto italiano); con "Scramble To Any Amphibious Assault" i caccia italiani
  scramblano nella zona di scarico: il motore ricarica il carico prima della battaglia navale, un
  trasporto affondato porta con sé le unità (Northern Italy: carro + fanteria = TUV −9, i difensori
  restano 0) e i trasporti superstiti si ritirano col carico (Sicily: 2 "ritirati"). Hard Beta ha già
  il controllo (`isLostToScramble`), Hard no. Pro+: `checksLandingScramble` = sempre. Il diario
  attribuiva l'esito giusto ma lo descriveva male: ora "PERSI IN MARE (battaglia navale in <zona>
  prima dello sbarco ...)" o "SBARCO ANNULLATO (...)" quando le unità sbarcate mancano, i difensori
  non hanno perso nulla e c'è stata una battaglia mia in una zona di mare confinante nel round.
  (Verificato su codice, mappa e numeri del diario: il log della partita non ha il dettaglio.)

#### Test
- `ValutazioneTest`: memoria (stessa evidenza ⇒ stessa probabilità; trasporti spariti ⇒ 0.6, 0.36),
  `remember` (stato/evento), Asse legge 2 da piazzamenti UK in Sud Africa + attacco alla flotta
  italiana, Alleati leggono A dalla guerra all'URSS al R3 (valore tenuto al R4), firme nuove nel file.
- `ProPlusTuningTest`: i due agganci (Hard: no scramble check, nessuno strafe scartato; Pro+ sì, soglia
  60% a Equilibrato). `AutoplayTest`: colonne VC 4/8/12, tabelle per configurazione, primo sbarco
  (battaglia/presenza, niente bombardamenti/Africa), colonna trasporti.
- Golden Hard (`HardNeutralityGoldenTest`, `HardPriorityGoldenTest`), `DiaryNeutralityTest`, tutto
  `:game-core:test` e `:proplus-autoplay:test` verdi in locale.
- Verifica locale (firme finali): 1 partita A/2, 2 round, seme 1, 45 s. Lettura Asse R2: 2 al 66%
  corretta (indizi: piazzamenti UK in Sud Africa, attacco UK alla flotta italiana); Alleati: A 70% (R1),
  74% (R2), corretta. (Prima di togliere Northern Italy dalla lista "sud" gli Alleati leggevano A al 40%
  al R1: D saliva per 2 unità tedesche parcheggiate lì.) In sandbox fallisce solo
  `ContentDownloaderIntegrationTest` (scarica da internet, rete bloccata); `spotlessApply` segnala un
  errore del lint `expandwildcardimports` (Java-Parser), non del formato: la release non lo esegue.

#### Autoplay in CI (run 42387525038, commit 68f095c, tutto verde)
Release 8 min, autoplay 12 partite da 12 round (2 min 50 s - 7 min 24 s ciascuna). Nessuna vittoria
entro 12 round. VC R12 medie Asse/Alleati: A/1 7.5/3.5, A/2 6/5, D/1 4.5/6.5, D/2 5.5/5.5, C/1 6/5,
Hard 5/6. Lettura, probabilità media del piano reale / % round con lettura corretta, **R1-R8** (stessi
round dell'autoplay precedente; 8bfb575 = 1 seme, 68f095c = media di 2 semi):

| Config | Alleanza | 8bfb575 | 68f095c |
|---|---|---|---|
| A/1 | Asse | 59% / 100% | 40% / 43% |
| A/1 | Alleati | 52% / 88% | 75% / 100% |
| A/2 | Asse | 35% / 29% | 74% / 100% |
| A/2 | Alleati | 50% / 88% | 70% / 100% |
| D/1 | Asse | 53% / 86% | 56% / 71% |
| D/1 | Alleati | 34% / 38% | 23% / 0% |
| D/2 | Asse | 29% / 0% | 72% / 100% |
| D/2 | Alleati | 26% / 25% | 23% / 6% |
| C/1 | Asse | 56% / 100% | 48% / 43% |
| C/1 | Alleati | 45% / 88% | 41% / 81% |

- Migliorato: Asse distingue 2 (A/2, D/2 100% corretta); Alleati leggono A al 70-75% stabile.
- **D non riconosciuto (peggio)**: nelle partite D la Germania di Pro+ non porta MAI unità di terra
  nella lista "sud" né attacca nel Mediterraneo (misure sempre 0 in R1-R12, 4 partite), TUV a Est
  0.4-0.5 come in A, 0 trasporti tedeschi ⇒ gli indizi di A "pochi trasporti" e "poche unità al sud"
  valgono 1 anche in D. Il piano D, per la Germania, non produce il comportamento della sua firma:
  problema del piano (logistica D: raccolta Greater Southern Germany/Northern Italy/Southern Italy),
  non della lettura. Unico indizio D funzionante: nessuna guerra all'URSS al R3.
- **Asse legge peggio 1 nei primi round** (A/1, C/1): (a) "attacchi alleati su territori italiani vs
  costa tedesca" vale 1 per il piano 2 già al R1-R2 anche col piano 1 (l'UK attacca Ethiopia/Italian
  Somaliland/flotta italiana con la logica di Hard in ogni piano) e, non essendoci poi attacchi né in
  Italia né sulla costa tedesca, la quota resta "non disponibile" e la memoria **non decade mai**
  (difetto di progetto: per le quote di eventi serve decadimento anche senza misura); (b) anche col
  piano 1 l'UK piazza ~44% in Sud Africa (acquisti di Hard fuori dal mix). Valori non ritoccati.
- Primo sbarco alleato: R1 Holland Belgium in 2 partite (unità britanniche a fine round in un
  territorio tedesco senza battaglia registrata: da verificare), altrimenti R6-R12 (Norway, Denmark,
  Holland Belgium, Greece); D/1 seme 2 nessuno. Trasporti a fine partita: USA 9-22 (Hard 31-35), UK
  1-12 (Hard 14-18), Germania 0 ovunque, Italia 0-22.

### Step OPERAZIONI ANFIBIE — porto, raccolta, sbarco, spola (2026-11-07)

Vedi "Operazioni anfibie". Classi Pro toccate (solo agganci, default = Hard): `ProTuning` (+`heldUnits`),
`ProNonCombatMoveAi` (unità tenute = non muovibili in `findUnitsThatCantMove`). Pro+: `OperazioniAnfibie`
(nuova), `ProPlusAi` (acquisti delle operazioni sul tabellone reale, esecuzione prima del
non-combattimento), `ProPlusTuning` (ordini con le operazioni, minima = desiderata sui bersagli solo via
mare, `hold`/`heldUnits`), `PianoAttivo` (operazioni, bersagli come obiettivi), `Strategia` (`Operazione`,
`Porto`, parsing e nomi), `DiaryRecorder` (blocco "Operazioni anfibie", riparazioni), JSON della
strategia (4 piani, raccolta tedesca di D). Autoplay: `Monitor` (sbarchi veri, trasporti inattivi,
`beforeStep`), `Riepilogo`, `RiepilogoGenerale`, `AutoplayRunner` (1 riga), workflow (B/1, 14 partite).

Come si aggancia a Hard (cosa è riusato): lo sbarco resta il combattimento di Hard
(`ProCombatMoveAi` + `ProTransportUtils`/`ProMoveUtils.calculateAmphibRoutes`: trasporti carichi o
caricabili in raggio), guidato solo da priorità/soglie del piano (bersagli = obiettivi, minima =
desiderata); la stima della minaccia sulla flotta è quella della difesa di Hard
(`ProTerritoryManager.populateEnemyAttackOptions`, nemici reali dello step 3c) con
`ProOddsCalculator`; le mosse passano dal vero `IMoveDelegate` con le stesse `MoveDescription` di Hard
(carico con mappa unità→trasporto, trasporto + carico sulla rotta, scarico mare→terra); dopo, il
non-combattimento di Hard (`ProNonCombatMoveAi`: difesa, ammassamento, trasporti verso "best loading
territory"/"safest territory") muove tutto il resto e lascia ferme le unità tenute. Gli acquisti sono
obbligati in più dentro gli ordini del piano (`ProPlanPurchase`, quota del piano e piazzamento invariati).

#### Test
- `ai.pro.AmphibiousOperationsTest` (Global 1940 rinominata Europe, vero `MoveDelegate`, tabellone
  preparato): bersagli = obiettivi solo per le nazioni dell'operazione e dal round giusto; minima =
  desiderata per Normandy (solo via mare), Hard invariata (65, nessuna unità tenuta); UK carica a 110 e
  aspetta lo sbarco (stato "in rotta", stima su Normandy); dopo un turno carico senza sbarco ⇒ truppe a
  terra in UK ("bersaglio troppo forte"); nessun imbarco con 4 corazzate tedesche in 112 ("bloccata");
  il non-combattimento di Hard non muove le unità tenute; acquisti: 2 trasporti con 14 truppe in attesa;
  D: fanteria tedesca su trasporto italiano in 97 → Italia in 96 → Libia nel turno tedesco dopo.
  Trovato coi test: in Global 1940 "balanced" le corazzate sono trasporti da combattimento
  (`transportCapacity`) ⇒ l'operazione usa solo trasporti puri (`unitIsSeaTransportButNotCombatSea
  Transport`), le corazzate contano come scorta.
- `StrategiaFileTest` (operazioni dei piani, porti obbligatori, peso decrescente, vettori di default),
  `AutoplayTest` (primo sbarco vero, per alleanza, operazioni bloccate, colonna riparazioni).
- Verifica locale (1 partita D/1, 3 round, seme 1, 52 s, prima delle ultime correzioni): Italia R2
  carica in 97 e sbarca in Libia (1 fanteria + 1 antiaereo: corretto, gli antiaerei non salgono più);
  Germania R2 17 unità in Northern Italy, ma i trasporti italiani restano in 96 perché 97 non è sicura
  (flotta britannica) ⇒ nessun tedesco a bordo entro R3; UK R2 "bloccata" (110/109 non sicure, flotta
  UK distrutta al R1, chiede 1 cacciatorpediniere); USA R3 carica a 101 e va in 104; lo "sbarco" del
  diario contava anche sbarchi di Hard fuori bersaglio (Gibraltar, Iraq): ora solo i bersagli.


#### Autoplay in CI (run 42396636390, commit 3a02889, tutto verde: test 8 min 40 s, 14 partite da 12 round)
Nessuna vittoria entro 12 round. Primo sbarco vero alleato **in Europa** (British/Americans, unità
scaricate su terra nemica) per partita, seme 1 / seme 2:

| Config | Europa | USA: unità sbarcate (tutta la partita) | Trasporti inattivi Alleati (somma round) | VC R12 Asse/Alleati |
|---|---|---|---|---|
| A/1 | R7 Normandy (UK) / R6 Holland (UK) | 12 / 7 | 85 / 82 | 6/5, 8/3 |
| A/2 | R7 Denmark (USA) / R7 Greece (UK) | 38 / 38 | 99 / 102 | 6/5, 7/4 |
| D/1 | R9 Holland (UK) / R6 Normandy (UK) | 22 / 28 | 85 / 61 | 7/4, 6/5 |
| D/2 | R8 Normandy (USA) / R6 Greece (UK) | 42 / 12 | 107 / 119 | 4/7, 4/7 |
| C/1 | R7 Normandy (UK) / R5 Holland (UK) | 5 / 2 | 33 / 82 | 7/4, 5/6 |
| Hard | R6 Yugoslavia (UK) / R6 Holland (UK) | 30 / 40 | 173 / 185 | 7/4, 3/8 |
| B/1 | R8 Holland (UK) / R6 Greece (UK) | 4 / 4 | 54 / 64 | 8/3, 7/4 |

- **Alleati 1 (criterio: sbarco entro R6 in almeno metà)**: 4 partite su 8 con piano 1 (A/1, D/1, C/1,
  B/1, ognuna col seme 2) = metà, al limite; sempre britannici, mai l'Overlord USA. Hard: 2/2 al R6.
  Overlord USA bloccata quasi ogni turno dal R3-R4 ("scorta insufficiente per 110/109: win% nemica >
  20%", fino a 51 turni-motivo in D/1) e "bersaglio troppo forte" su Normandy (truppe rimesse a terra in
  UK, 6-13 volte): la flotta USA arriva in UK ma lo sbarco all'80% non c'è. Gli USA sbarcano **meno** di
  Hard nel piano 1 (2-28 unità contro 30-40). Il criterio "trasporti inattivi in calo rispetto a 68f095c"
  non è verificabile (la metrica non esisteva); rispetto a Hard nella stessa run gli Alleati Pro+ hanno
  33-119 turni-trasporto inattivi contro 173-185 (ma anche meno trasporti: USA 9-21 a fine partita
  contro 19-25).
- **Asse D (criterio: unità di terra tedesche in Nord Africa entro R5)**: 2 partite su 4. D/1 seme 2:
  1 carro in Libia al R3 (caricato al R2 a Northern Italy su trasporto italiano in 97), poi ondate fino a
  18 unità al R11; D/1 seme 1: 6 unità in Egypt (già dell'Asse) al R5. D/2 seme 1: carico tedesco al R2
  rimasto a bordo (trasporto italiano mai arrivato in 96: zona non sicura); D/2 seme 2: nessun imbarco
  ("porto 97 esposto": flotta britannica). La regola dei trasporti alleati funziona nel gioco reale.
- **Sea Lion (B, sperimentale)**: nessun tentativo sul Regno Unito (win% max 0% ogni round); Scotland
  attaccata al R3 (seme 2, 100%) e candidata al R4 (seme 1, 100%, scartata). "Leone marino" bloccata
  10-15 turni: trasporti vuoti fermi perché 112/113 non sono sicure.
- Hard identica: golden e `DiaryNeutralityTest` verdi in locale e in CI. `PlanLogisticsTest.theNeutral
  PlanBuysAsWithoutAStrategyFile` è fallito 1 volta su 5 in locale (passa 3/3 da solo): gli acquisti di
  Hard usano `Math.random` (`ProPurchaseUtils.randomizePurchaseOption`), instabilità preesistente.
- Correzione dopo la run: la colonna per configurazione "Alleati entro R6" usava il primo sbarco ovunque
  (sempre R1 Ethiopia, sbarco britannico di Hard in Africa orientale) ⇒ ora "Alleati in Europa entro R6".
- Da decidere (non tarato, per regola): soglia di sicurezza della flotta (Equilibrato: nemico ≤ 20%) e
  desiderata 80% sui bersagli solo via mare sono troppo prudenti per Overlord; il coordinamento UK+USA
  sullo stesso bersaglio non esiste (ognuno da solo non arriva all'80% su Normandy).

### Step OPERAZIONI ANFIBIE-BIS — coordinamento alleato (2026-11-07)

Vedi "Coordinamento alleato". Classi Pro toccate (solo agganci, default = Hard): `ProTuning`
(+`keepsBridgehead`), `ProCombatMoveAi` (chiamata dopo `keepsAttackNotWorthIt` per gli sbarchi). Pro+:
`TestaDiPonte` (nuova), `OperazioniAnfibie`, `ProPlusTuning`, `PianoAttivo`, `DiaryRecorder`/`AttackRecord`,
JSON (piano 1: fasi R1-2 / R3 / R4+, Mari +1 da R3). Autoplay: `Monitor`, `Riepilogo`, `RiepilogoGenerale`.
Test: `AmphibiousOperationsTest` (coppia USA+UK e ordine dei turni, minima 72 per gli USA su Normandy e 80
per il UK, Mari +1 da R3, navi UK "in arrivo" contate dagli USA, senza di esse flotta ferma con soglia 48%,
UK che raggiunge la flotta combinata, UK che rinforza la testa di ponte USA, rinforzi stimati e regola di
tenuta, Hard senza regola; aggiornati: truppe a terra nel porto di raccolta, flotta carica dal turno prima,
soglia 40%), `AutoplayTest` (USA in Europa occidentale per round, prima testa di ponte tenuta). Nei test su
Global 1940 servono USA in guerra con l'Asse e **alleati** del UK (in Europe 1940 USA-UK sono "Neutrality"
finché gli USA non entrano in guerra: la coppia vale solo da alleati).

#### Autoplay in CI (run 42404200388, commit 1586175, tutto verde)
Confronto con 28681cd (run 42399119888), seme 1 / seme 2; "USA ovest" = primo round e unità americane
sbarcate in Europa occidentale (Francia/Benelux/Norvegia/Danimarca/Germania) in tutta la partita:

| Config | USA ovest 28681cd | USA ovest 1586175 | Testa di ponte >= 2 round (1586175) | VC R12 Asse/Alleati 28681cd | 1586175 |
|---|---|---|---|---|---|
| A/1 | R9 9 / nessuno | R7 12 / R6 7 | R5 Norway (UK) / R6 Holland (UK) | 8/3, 8/3 | 8/3, 5/6 |
| D/1 | nessuno / nessuno | nessuno / R8 12 | nessuna / R10 Norway (USA) | 5/6, 5/6 | 5/6, 5/6 |
| C/1 | R8 6 / R10 9 | R8 13 / R8 17 | R8 Norway (USA) / R7 Norway (UK) | 7/4, 8/3 | 8/3, 8/3 |
| B/1 | R11 4 / R11 11 | R7 15 / R7 6 | R9 Normandy (UK) / nessuna | 6/5, 8/3 | 7/4, 7/4 |
| A/2 | R6 32 / R7 28 | R6 35 / R8 24 | | 7/4, 6/5 | 6/5, 7/4 |
| D/2 | R8 27 / R7 24 | R6 6 / R9 22 | | 5/6, 6/5 | 7/4, 3/8 |
| Hard | R7 25 / R8 17 | R10 27 / R10 8 | | 5/6, 6/5 | 5/6, 7/4 |

- **Criteri piano 1** (8 partite: A/1, D/1, C/1, B/1): sbarco USA in Europa occidentale entro R7 in 4/8
  (prima 0/8): metà, al limite (A/1 e B/1 sì, D/1 e C/1 no: R8). Testa di ponte tenuta >= 2 round in 6/8
  (metrica nuova, non c'è il confronto), ma metà sono sbarchi britannici di 2 unità in Norvegia/Benelux
  fatti da Hard, non teste di ponte coordinate. VC Alleati contro Asse A a R12: 3 e 6 (prima 3 e 3).
- **Coordinamento visto nei diari**: la sequenza USA sbarca → UK rinforza nello stesso round avviene (A/1:
  Normandy 90% con 12 rinforzi UK, contrattacco stimato 1% ⇒ tenuta; Holland/Normandy con 10-18 rinforzi
  UK in D/1 seme 2, C/1, B/1). Ma la maggior parte degli sbarchi USA su Holland Belgium sono tenuti dalla
  logica di Hard (valore positivo) anche con contrattacco stimato 96-100% dopo il rinforzo: la regola Pro+
  aggiunge sbarchi, non ne toglie; quelle teste di ponte vengono distrutte dal contrattacco tedesco.
- Piano 2 e piano D: nessun peggioramento netto in media (A/2 VC Alleati 4,5 → 5,4; D/2 6,5 → 4,8; Asse D
  VC medi 4.75 → 5.0; D/2 seme 2 crollo dell'Asse 3/8). Con 2 semi la varianza è alta.
- Hard identica: golden e `DiaryNeutralityTest` verdi in locale e in CI.
- Da decidere: scartare gli sbarchi di chi muove per primo su un bersaglio comune quando la tenuta dopo il
  rinforzo è oltre soglia anche se Hard li terrebbe (oggi non si scarta nulla); bersaglio unico condiviso
  (oggi il primo bersaglio comune su cui il primo sbarca, spesso Holland per priorità di Hard).

### Step OPERAZIONI ANFIBIE-BIS, chiusura — stesso bersaglio e scarto delle teste di ponte (2026-11-07)

Hook `ProTuning.dropsLanding` (default vuoto) + `ProPlusTuning.dropsLanding`, `TestaDiPonte.coppieSu` /
`bersaglioScelto` / `testaDiPonteAlleata`, motivi `bridgehead_other_target` e `bridgehead_not_held`
(`Italian.REASONS`). Vedi "Coordinamento alleato" (ultimo punto). Test in `AmphibiousOperationsTest`
(solo il bersaglio della coppia; scarto con contrattacco oltre soglia anche se Hard lo terrebbe, Hard
niente; tenuto con i rinforzi; il secondo non sbarca altrove con la testa di ponte alleata). Golden e
`DiaryNeutralityTest` verdi.

#### Autoplay in CI (run 42410637712, commit 315bcc2, tutto verde) contro 1586175 (run 42404200388)
Piano 1 = 8 partite (A/1, D/1, C/1, B/1, 2 semi). Perdite misurate dal diario: "sbarco" = attaccanti
americani persi nelle battaglie di sbarco in Europa occidentale; "contrattacchi" = difensori alleati
persi negli attacchi dell'Asse su territori americani di Europa occidentale (anche britannici di rinforzo).

| Metrica (piano 1) | 1586175 | 315bcc2 |
|---|---|---|
| Sbarco USA in Europa occidentale entro R7 | 4/8 | 2/8 |
| Unità USA sbarcate in Europa occidentale (somma) | 82 | 25 |
| Perse nelle battaglie di sbarco | 33 | 10 |
| Perse nei contrattacchi su territori USA | 177 | 39 |
| Testa di ponte tenuta >= 2 round | 6/8 (2 USA) | 7/8 (2 USA) |
| VC Alleati contro Asse A a R12 | 3, 6 | 3, 3 |
| Sbarchi scartati dalle regole nuove | - | 19 "non tenibile", 7 "altro bersaglio" |

- Le regole fanno quello che chiedono: gli sbarchi suicidi spariscono (perdite −80%), ma con essi quasi
  tutti gli sbarchi USA. Gli scarti "non tenibile" sono quasi tutti su **Holland Belgium** (confina con
  la Germania): contrattacco stimato 100% anche con 6-20 rinforzi britannici. Normandy Bordeaux è
  raramente pianificata (sotto la minima 72% o non raggiungibile), quindi il bersaglio della coppia
  scende a Holland e viene scartato. Criteri del piano 1 non raggiunti (sbarco entro R7 2/8, VC come
  28681cd); le teste di ponte tenute sono ancora soprattutto britanniche fatte da Hard.
- Piano 2 / D / Hard (VC R12 Asse/Alleati, 1586175 → 315bcc2): A/2 6/5, 7/4 → 7/4, 7/4; D/2 7/4, 3/8 →
  4/7, 6/5; Hard 5/6, 7/4 → 6/5, 7/4. Nessun peggioramento netto (2 semi, varianza alta).
- Lettura: il collo di bottiglia non è più la tenuta ma la forza dello sbarco su Normandy (truppe USA in UK
  e trasporti nella stessa zona nello stesso turno) e la capacità di rinforzo britannica (trasporti UK
  pochi o fuori raggio: rinforzi 0 in parte degli scarti).

- `DiaryNeutralityTest` reso robusto (run 42414747630 fallita sul controllo preliminare "replay without
  diary is reproducible": due turni senza diario con acquisti diversi, 2 o 3 artiglierie; in locale 2
  su 13 su 574ad7b, 0 su 6 su 92d6059, 1 su 6 allo step 3b): le mosse si confrontano sempre, gli
  acquisti (Hard usa `Math.random` in `ProPurchaseUtils.randomizePurchaseOption`) solo in un tentativo
  in cui due ripetizioni senza diario comprano uguale (max 4 tentativi). 6/6 verdi in locale.

#### Autoplay in CI (run 42418306952, commit 011a5ac, tutto verde) — chiusura dello step
Piano 1 = 8 partite (A/1, D/1, C/1, B/1 × 2 semi). Perdite dal diario come sopra.

| Metrica (piano 1) | 1586175 | 315bcc2 | 011a5ac |
|---|---|---|---|
| Sbarco USA in Europa occidentale entro R7 | 4/8 | 2/8 | 1/8 |
| ... entro R9 | 7/8 | 4/8 | 3/8 |
| Unità USA sbarcate (somma) | 82 | 25 | 49 |
| Perse nelle battaglie di sbarco | 33 | 10 | 12 |
| Perse nei contrattacchi su territori USA | 177 | 39 | 38 |
| Testa di ponte tenuta >= 2 round (di cui USA) | 6/8 (2) | 7/8 (2) | 8/8 (2) |
| VC Alleati contro Asse A a R12 | 3, 6 | 3, 3 | 3, 3 |
| Partite con "Overlord in stallo" | - | - | 7/8 |

- **Perché l'accumulo non parte**: le truppe USA non arrivano mai in United Kingdom (righe "Americans 0
  unita' in United Kingdom" quasi ovunque). I trasporti USA caricano a Eastern United States e si
  fermano carichi in **104 Sea Zone** (A/1 seme 2: 9 → 27 truppe a bordo dal R4 al R12) perché 110 Sea
  Zone non è mai sicura ("scorta insufficiente per 110: win% nemica 86-100% > soglia 48%", aviazione e
  sottomarini tedeschi; la flotta britannica non basta a renderla sicura). La rotta prova solo la zona di
  raccolta più vicina (110), mai 109. Hard non usa trasporti già carichi (vedi sopra) ⇒ quelle truppe
  non sbarcano mai. La riga di accumulo conta solo truppe in UK o a bordo nelle zone di raccolta, quindi
  segna 0 anche con 27 truppe in 104 (corretto per lo sbarco, fuorviante come "accumulo").
- Stallo segnato in 7 partite su 8 (dal R7, una dal R10): la regola funziona e porta lo stato del piano
  a IN RITARDO / IN CRISI; nessun cambio di piano (3d).
- Gli sbarchi USA che avvengono sono pochi e ancora soprattutto fuori Overlord (Norway/Normandy tardi,
  R8-R12). Holland Belgium attivo dal R8 in A/1 seme 2 (riga "win% Holland Belgium").
- Piano 2 / D / Hard (VC R12 Asse/Alleati, 315bcc2 → 011a5ac): A/2 7/4, 7/4 → 6/5, 7/4; D/2 4/7, 6/5 →
  4/7, 3/8; Hard 6/5, 7/4 → 5/6, 7/4. Nessun peggioramento netto.
- **Step OPERAZIONI ANFIBIE chiuso** (decisione di Matteo). Criteri del piano 1 non raggiunti. Aperto per
  lo step 3d: la logistica atlantica USA (zona di raccolta 110 mai sicura, nessun ripiego su 109 né su
  sbarco diretto da 104, flotta di scorta USA/UK insufficiente) e l'uso di "Overlord in stallo" per
  cambiare piano.

### Step 3d-1 — postura, cambio piano, contromosse + fix soste/scorta dei trasporti (2026-11-08)

Vedi "Postura, cambio piano, contromosse" e "Operazioni anfibie" (soste sicure e scorta). Classi: nuova
`strategia/Contromosse`; modificate `Strategia` (`Parametri`, `Vittoria`, `subentri`, `contrasta`,
`contromosse`, punti critici concreti con `da_round`/`a_round`), `StatoMaggiore` (`cambi`, `cambia`,
`roundPiano`), `Valutazione` (decisione a inizio round, proroga delle tappe), `StalloOperazioni.riparti`,
`PianoAttivo` (postura, contro-obiettivi, `roundSubentro`, rischio −1 in DIFENSIVA), `ProPlusTuning` (quota 0
in DIFENSIVA), `OperazioniAnfibie` (rientro, soste/scorta/pericolo, limite deviazioni), `ProPlusAi`,
`DiaryRecorder` (intestazione), autoplay `Monitor`/`Riepilogo`/`RiepilogoGenerale`; JSON (stato_maggiore,
subentri, contrasta, punti critici). Nessuna classe Pro toccata.
- Scoperta: in Europe 1940 gli Alleati partono con 8 VC su 11 (Asse 3): "VC tenute" non misura la loro
  corsa (Honorable 9 ⇒ quasi vinta dal R1). La corsa usa le condizioni dell'XML: Asse 8 VC, Alleati
  Germany + Southern Italy (`stato_maggiore.vittoria`).
- Test nuovi: `ContromosseTest` (13: file dati, scarti del parser, cambio con 2 round di crisi, nessun cambio
  con 1 round / IN LINEA / crisi di un altro piano, inerzia 3 round e massimo 2 cambi, bonus "contrasta", file
  reale: Overlord in stallo R7-R8 ⇒ piano 2 al R8 con ordini del piano 2 nello stesso round e tappe non subito
  in ritardo, piano N sempre NESSUNA, corsa pari/vantaggio/nemico più veloce, DIFENSIVA, CONTRASTO su Romania,
  RALLENTAMENTO e lettura al 50% senza effetti, effetti su PianoAttivo); `AmphibiousOperationsTest` (+7: rientro
  da 104 a United Kingdom, trasporto in transito non bloccato, nessuna sosta sicura ⇒ la flotta resta, scorta
  che accompagna, niente trasporto solo fuori porto, perdita al round prima ⇒ zona evitata, perdita di 3 round
  prima dimenticata); `AutoplayTest` (+1: piani e posture). Golden e `DiaryNeutralityTest` verdi.
- Verifica locale: 1 partita A/1 da 2 round (38 s): posture Alleati R1 RALLENTAMENTO (A letto 72%,
  contro-obiettivi Finland e Romania), R2 CONTRASTO (Asse +1 VC/round); Asse R1-2 OFFENSIVA.
- CI: run 42428388452 (4a6660e) interrotta dallo spegnimento del runner, il re-run è rimasto "queued"
  senza job e non si annulla; poi le Actions del fork si sono fermate (il push 4b17015 non ha creato
  run). Riattivate da Matteo; applicate le regole di consumo (sezione sopra).
- Il 2026-11-08 GitHub ha avuto ~1 ora di 504 sui download delle release (asset del gioco, Gradle, Kotlin):
  run 42466240207 verde al 3° tentativo (test + release); autoplay saltato per la condizione `success()`
  (corretta in 0fa7e03).

#### Autoplay in CI (run 42475178239, commit 0fa7e03, tutto verde) contro a9b51b3 (run 42420519719)
a9b51b3 = stesso codice di 011a5ac (commit solo doc), secondo campione; la run 42418306952 di 011a5ac
dava VC Alleati in A/1 3 e 3, questa 5 e 4 (varianza tra due campioni dello stesso codice).

| Metrica | a9b51b3 (= 011a5ac) | 0fa7e03 (3d-1) |
|---|---|---|
| Cambi di piano Alleati (12 partite Pro+) | - | 1 (D/1 seme 1: 1 → 2 al R9) |
| Cambi di piano Asse | - | 1 (D/1 seme 1: D → A al R11) |
| Cambi con piano IN LINEA / ping-pong | - | 0 / 0 |
| Partite piano 1 IN CRISI ≥ 2 round senza cambio | - | 6/8 ("nessuna alternativa migliore") |
| VC Alleati R12 contro Asse A (A/1) | 5, 4 (011a5ac: 3, 3) | 3, 4 |
| VC Alleati R12, media delle 6 configurazioni Pro+ | 4.75 | 5.6 |
| Sbarco USA in Europa occ. entro R7 (piano 1) | 2/8 | 5/8 |
| Unità USA sbarcate in Europa occ. (piano 1, somma) | 45 | 54 |
| Trasporti USA persi, piano 1 (8 partite) | 10 (113 comprati) | 19 (120) |
| Trasporti USA persi, piano 2 (4 partite) | 10 (84) | 24 (85) |
| Trasporti USA persi, Hard (2 partite) | 8 | 3 |

Trasporti USA persi per round (somma delle partite, R1-R12): piano 1 a9b51b3 0 0 0 1 1 0 1 0 2 0 2 3,
3d-1 0 0 0 0 3 0 1 5 2 4 1 3; piano 2 a9b51b3 0 0 0 0 1 3 0 1 0 0 1 4, 3d-1 0 0 2 1 1 0 2 4 5 4 4 1
(persi = trasporti a fine round prima + comprati − trasporti a fine round; non distingue affondati in
sosta da persi negli sbarchi del combattimento di Hard).
- **Cambio 1 → 2** (D/1 seme 1): piano 1 IN CRISI R8 (Overlord in stallo) e R8-R9 ⇒ piano 2 al R9 (2 0.31
  contro 1 0.19); Libya+Tobruk raggiunta al R11 (tappa R5 prorogata), Southern/Northern Italy in ritardo
  al R12; VC R12 3/8 (Alleati 8), la migliore delle partite piano 1.
- **Perché il piano 1 in crisi non cambia nelle altre 6 partite**: il punteggio del piano in vigore
  (0.40-0.72) resta sopra quello del 2 (0.29-0.52). Causa principale: `bonus_contrasto` 0.25 al piano
  1, che `contrasta` A/B/C, letti oltre 0.5 in quelle partite (A/1 65-74%); il piano 2 contrasta solo D.
  Il bonus premia il piano in vigore anche quando è in crisi. Non tarato (da decidere).
- Regole nuove dei trasporti attive: "nessuna sosta sicura" 0-7 volte per partita, "trasporti senza
  scorta" 0-4, "zona pericolosa" 0-4, rientro truppe a bordo 0-5. Ciononostante i trasporti USA persi
  sono aumentati (piano 1: 10 → 19, piano 2: 10 → 24), insieme agli sbarchi USA (piano 2: 53 → 105
  unità sbarcate in Europa occidentale): le perdite più probabili sono negli sbarchi decisi dal
  combattimento di Hard, che le soste sicure non coprono. Non verificato battaglia per battaglia.
- Posture: tutte e 4 usate; RALLENTAMENTO/CONTRASTO frequenti per gli Alleati nei R1-R5 contro A (A letto
  60-74%), DIFENSIVA solo con IN CRISI (R8-R12). Asse quasi sempre OFFENSIVA/RALLENTAMENTO.
- Hard identica: golden e `DiaryNeutralityTest` verdi in CI.

### Step 3d-1-bis — bonus "contrasta", trasporti negli sbarchi, rientro, autoplay (2026-11-08)

Vedi "Postura, cambio piano, contromosse" (formula), "Trasporti negli sbarchi del combattimento" e
"Rientro". Classi: nuove `proplus/TrasportiSbarco`, `pro/ProLandingTransports` (record); modificate
`Contromosse` (bonus solo alle alternative, motivo con i punteggi), `OperazioniAnfibie` (memoria del
pericolo nel rientro, `combinedArrivals` statico), `ProPlusTuning` (due override), `DiaryRecorder`/
`AttackRecord`/`Italian`, autoplay `Monitor`/`RiepilogoGenerale`. Classi Pro: solo hook con default vuoto
(`ProTuning` +2, `ProDecisionRecorder.landingTransports`) e le due chiamate (`ProCombatMoveAi`,
`ProMoveUtils`).
- Test nuovi: `ContromosseTest` +2 (piano in vigore in crisi senza bonus ⇒ cambio al 2; "nessuna alternativa
  migliore" con le parti dei punteggi); `AmphibiousOperationsTest` +6 (rientro: zona con perdite ⇒ soglia
  dimezzata; sbarco da una zona più sicura con la rotta del combattimento che scarica da lì e Hard senza zona
  propria; navi del partner contate nella raccolta comune; perdita ovunque ⇒ scartato coi numeri; guadagno
  maggiore ⇒ tenuto; obiettivo critico sopra la desiderata ⇒ tenuto, sotto ⇒ scartato); `AutoplayTest` +1.
  Test AI di game-core (394, golden Hard e `DiaryNeutralityTest` compresi) e autoplay verdi in locale.
- Verifica locale (2 partite da 2 round, B/1 e A/1): nel diario le righe "trasporti esposti dopo lo sbarco"
  scartano sbarchi mediterranei con trasporti esposti (Egypt, Malta, Morocco, Ethiopia: perdite attese 7-27
  TUV contro guadagni 2-5). Atteso: meno sbarchi "a perdere"; da verificare in CI che gli sbarchi USA in
  Europa entro R7 restino ≥ 4/8.


#### Autoplay in CI (run 42495914034, commit fb492f7, tutto verde) contro 3d-1 (0fa7e03, run 42475178239) e 011a5ac (run 42418306952)
Trasporti persi: 3d-1-bis contati dal `Monitor` (spariti tra due passi); 3d-1 e 011a5ac stimati come
"trasporti a fine round prima + comprati − a fine round" (non identico, ma stesso ordine di grandezza).

| Metrica | 011a5ac | 3d-1 | 3d-1-bis |
|---|---|---|---|
| Trasporti USA persi, piano 1 (8 partite) | 10 | 19 | 2 |
| Trasporti USA persi, piano 2 (4 partite) | 10 | 24 | 0 |
| Trasporti USA persi, Hard (2 partite) | 8 | 3 | 3 |
| Sbarco USA in Europa occ. entro R7 (piano 1) | 1/8 | 5/8 | 1/8 |
| ... entro R9 (piano 1) | 3/8 | - | 3/8 |
| Partite piano 1 IN CRISI >= 2 round | - | 7/8 | 5/8 |
| ... con cambio verso il 2 | - | 1 | 1 (D/1 seme 1, R9: 2 0.43 contro 1 0.31) |
| ... con "nessuna alternativa migliore" e punteggi | - | 6 | 4 (C/1 ×2, B/1 ×2: 1 0.27-0.37 contro 2 0.20-0.38) |
| Ping-pong / cambi con piano IN LINEA | - | 0 / 0 | 0 / 0 (D/2 seme 2: 2 → 1 al R11, un solo cambio) |

- La regola dei trasporti scarta 16-69 righe di sbarchi per partita Pro+ (0 in Hard), "scarico spostato"
  0-2, obiettivo critico 1 (Leone marino in B). Per Normandy il guadagno è 0-6 (produzione 2 × win% + TUV
  battaglia) contro 7-19 TUV di trasporti soli in 105/110 ⇒ quasi sempre scartato: i trasporti USA non si
  perdono più, ma gli sbarchi USA in Europa tornano ai livelli di 011a5ac. Criterio "≥ 4/8 entro R7" non
  raggiunto. Causa: il valore della conquista di Hard (solo produzione) ignora il valore di Normandy come
  obiettivo/testa di ponte del piano, e le navi di scorta propria contano come perdita.
- VC R12 Alleati (media delle 6 configurazioni Pro+): 5.08 (3d-1: 5.6); Hard 7/4 (Asse/Alleati).
- Hard identica: golden e `DiaryNeutralityTest` verdi in CI.

### Step 3d-1-bis, chiusura — valore strategico nel guadagno degli sbarchi (2026-11-08)

Decisione di Matteo: prima opzione del report (valore strategico del bersaglio nel guadagno), eccezione
"critico" non estesa, tutto il resto invariato (soglie, soste sicure, rientro); **tema sbarchi chiuso, si
passa al 3d-2**. Codice: `TrasportiSbarco` (formula sopra), `PianoAttivo.pesoObiettivoFase` /
`pesoBersaglioOperazione`. Test: `AmphibiousOperationsTest` +1 (valore strategico di Normandy nel piano 1:
sbarco tenuto, testo del guadagno); i test della regola senza valore strategico usano il piano 3 degli
Alleati (Normandy né obiettivo né bersaglio); il test dell'obiettivo critico ha 6 trasporti esposti (42 TUV >
guadagno 39.7) perché il valore strategico del Regno Unito in B (40) ora basta da solo. 395 test AI di
game-core e autoplay verdi in locale.


#### Autoplay in CI (run 42500350471, commit f4446c8, tutto verde) — chiusura del tema sbarchi
Trasporti persi dal `Monitor` per 3d-1-bis e chiusura; per 011a5ac e 3d-1 stima "fine round prima +
comprati − fine round". TUV perso in trasporti / TUV sbarchi solo dal 3d-1-bis (colonna nuova).

| Metrica | 011a5ac | 3d-1 | 3d-1-bis (fb492f7) | chiusura (f4446c8) |
|---|---|---|---|---|
| Trasporti USA persi, piano 1 (8 partite) | 10 | 19 | 2 | 12 |
| Trasporti USA persi, piano 2 (4 partite) | 10 | 24 | 0 | 5 |
| Sbarco USA in Europa occ. entro R7 (piano 1) | 1/8 | 5/8 | 1/8 | 2/8 |
| USA piano 1: TUV perso in trasporti / TUV sbarchi | n/d | n/d | 14 / 84 | 84 / 96 |
| USA piano 2: TUV perso in trasporti / TUV sbarchi | n/d | n/d | 0 / 89 | 35 / 51 |
| VC Alleati R12 (media delle 6 configurazioni Pro+) | 4.75 | 5.6 | 5.08 | 5.08 |

- Piano 1 IN CRISI >= 2 round: 4 partite, 1 cambio verso il 2 (B/1 seme 1, R9: 2 0.36 contro 1 0.23), 3 con
  "nessuna alternativa migliore" e i punteggi; nessun ping-pong (1 cambio Asse D → A in D/2).
- Il valore strategico rende di nuovo convenienti gli sbarchi sui bersagli del piano (trasporti persi risaliti
  a 12, sotto i 19 del 3d-1 ma sopra i 10 di 011a5ac), ma gli sbarchi USA entro R7 restano 2/8: il limite
  principale non è più la regola dei trasporti ma l'accumulo/stallo di Overlord (Overlord in stallo in 8/8 partite).
- Hard identica: golden e `DiaryNeutralityTest` verdi in CI. **Tema sbarchi chiuso** (decisione di Matteo).

### Step 3d-2 ridotto — strumenti di ritardo (2026-11-08)

Decisione di Matteo: il deterministico fa il "COME" (congelato), le scelte strategiche passeranno a un decisore via
contratto JSON (step successivo); qui solo strumenti eseguibili con interruttori, nessuna formula di convenienza (uno
"step 3d-2" con formule di convenienza era stato ipotizzato e abbandonato). Vedi "Strumenti di ritardo". Classi nuove
`strategia/Tattiche`, `StrumentiRitardo`; modificate `Strategia` (`ritarda`, `zone_di_passaggio`, `Ritardo`),
`Contromosse` (tattiche nello stato strategico + diario), `PianoAttivo` (interruttori, lettura, caccia),
`ProPlusTuning.dropsLandAttack`, `ProPlusAi`, `DiaryRecorder`/`Italian`, autoplay `Monitor`/`Riepilogo`/
`RiepilogoGenerale`; classi Pro: solo l'hook `ProTuning.dropsLandAttack` (default vuoto) e la sua chiamata in
`ProCombatMoveAi`.
- Test nuovi: `DelayToolsTest` (10: decisore per ruolo/postura/fronti, piano N e Asse senza strumenti, blocco su
  Belarus vuota con fanteria da Smolensk, ritirata da Belarus verso Novgorod, contrattacco solo su stack isolati e Hard
  mai, blocco navale in 111 con Sea Lion letto al 70%, niente blocco sotto soglia, caccia a un trasporto carico in 112
  con peso 15, perdite dei blocchi dal registro); `AutoplayTest` +1 (sezione 3d-2). 416 test AI di game-core e
  autoplay verdi in locale (golden Hard e `DiaryNeutralityTest` compresi).
- Nota: con la regola letterale "mai togliere fanteria da territori minacciati" il test con 6 fanterie a Smolensk non
  trovava fonti (Smolensk raggiungibile dai carri e dagli aerei tedeschi): da qui la regola "resta sotto soglia senza".
- Verifica locale (A/1, 2 round, 43 s): Alleati in RALLENTAMENTO dal R1 ⇒ strumenti attivi per tutte le nazioni
  alleate (Russians anche per ruolo); blocchi R1-R2: 6 (quasi tutti "lasciata" in territori gia' presidiati: Bessarabia,
  Eastern Poland, Baltic States; 1 in Alexandria), 1 perso; 1 attacco britannico scartato dalla regola
  "solo stack isolati" (Anglo Egyptian Sudan 84% < desiderata 85%); nessuna ritirata, nave o caccia in 2 round.

#### Autoplay in CI (run 42506232917, commit 2853ee7, tutto verde) contro f4446c8 (run 42500350471)
Gli artefatti per partita di f4446c8 non sono scaricabili dalla sandbox (host Azure degli artefatti bloccato dal proxy) e
`autoplay-latest` e' stato ricreato: per f4446c8 valgono solo i numeri gia' registrati qui (cadute di Novgorod/Russia non
misurate prima di questo step).

| Metrica | f4446c8 | 2853ee7 (3d-2) |
|---|---|---|
| VC Alleati R12, media delle 6 configurazioni Pro+ | 5.08 | 4.25 |
| VC Alleati R12 contro Asse A (A/1, A/2) | - | 3.5 / 3.5 |
| Russia (Mosca) caduta, partite Pro+ | n/d | 6/12 (R9-R12); Hard 0/2 |
| Novgorod caduta, round medio | n/d | Pro+ R4-R6 per configurazione; Hard R3.5 |
| Volgograd caduta | n/d | 8/12 Pro+ (R6-R12); Hard 2/2 (R5, R8) |

Strumenti (12 partite Pro+, somma): blocchi terrestri Russians 237 (224 "lasciata", 13 "portata"), persi 124; Germans 49 /
19 (Asse in RALLENTAMENTO 33 round su 144); British 19/12; Italians 6/1. Ritirate: Russians 19 (539 unita' arretrate),
Germans 11 (189), British 6 (45), Italians 9 (38). Blocchi navali: 21 navi mandate/lasciate, 15 perse (Germans 7/7).
Caccia ai trasporti: 34 zone segnate, **0 trasporti affondati**. Attacchi scartati da "solo stack isolati" (righe del
diario, piu' stadi della stessa pianificazione): Russians 212, Germans 130, Italians 69, British 47, Americans 14.
- Giudizio (non tarato): gli strumenti si attivano dove previsto (Russians per ruolo in tutte le partite, posture per
  le altre nazioni); il blocco terrestre e' quasi sempre "lasciata" in territori gia' presidiati (effetto scarso); la
  caccia non produce affondamenti (il bonus 15 non basta a far attaccare Hard); i blocchi navali tedeschi si perdono
  tutti. Peggioramento netto probabile per gli Alleati (VC −0.83 di media, Mosca cade in 6/12): ipotesi principale la
  regola "solo stack isolati" sui russi (212 scarti) + ritirate che cedono territorio (reddito russo in A: 28 → 1-8 a
  R9). Varianza alta (2 semi), ma la direzione e' negativa. Non tarato: da decidere.

### Step CONTRATTO STRATEGICO — decisore, stato strategico e direttive JSON (2026-11-08)

Decisioni di Matteo sul 3d-2 applicate prima del resto: (a) strumenti di ritardo tutti spenti nel decisore a regole
(`Tattiche.spente()`; la regola del 3d-2 resta come `Tattiche.perRuoloEPostura`, usata dai test) ⇒ Pro+ torna a f4446c8
per la parte strumenti; (b) paletto del prelievo di fanteria invariato; (c) fanterie "lasciate" non contano come blocchi
(registro `blocchi` = portate, `blocchi_lasciati` a parte; `Monitor` conta `blocchi_lasciati` separatamente). Poi il
contratto: vedi "Contratto strategico" e `proplus/strategia/contratto-v1.md`.
- Classi nuove (`ai/proplus/strategia/`): `Decisore`, `DecisoreRegole`, `DecisoreFile`, `DecisoreLlm`, `Decisori`,
  `Ingresso`, `Direttive`. Modificate: `Valutazione` (flusso del decisore, `Risultato.ingresso`), `PianoAttivo` (legge
  solo le direttive), `Tattiche`, `Contromosse` (tattiche spente), `TrasportiSbarco` (attendi, tetto delle perdite),
  `ProPlusTuning` (soglia minima assoluta), `StrumentiRitardo` (punto c), `ProPlusAi` (rapporti delle operazioni),
  `DiaryRecorder` (file del contratto), `ProPlusSettingsDialog` (riga Decisore), autoplay `AutoplayOptions`
  (`--decisore`), `AutoplayRunner`, `Monitor`, `Riepilogo` (`contratto`), `RiepilogoGenerale` (sezione), workflow
  autoplay (JSON del contratto solo delle partite seme 1 nello zip). **Nessuna classe Pro toccata** (Hard identica).
- Golden Pro+ (`ProPlusGoldenTest`): registrato sul codice di f4446c8 + punto a, **identico dopo il refactoring**
  (verde). Report sul round 1 di Europe 1940 reale (mappa clonata in sandbox, `PROPLUS_GOLDEN_EUROPE_XML`): identico
  prima/dopo salvo le chiavi nuove della voce dello storico (`direttive`, `decisore`). Golden Hard e
  `DiaryNeutralityTest` verdi.
- Test nuovi: `ContrattoStrategicoTest` (9: direttive delle regole valide con strumenti spenti e operazioni lanciate;
  ingresso con tutti i campi ed entro 20.000 caratteri; file che cambia postura/rischio/operazioni/bersagli/tattiche con
  i limiti e gli avvisi; operazione annullata; cambio piano ammesso da file; cambio non ammesso ⇒ ripiego; terzo cambio
  rifiutato dai paletti; file non JSON / mancante / postura sconosciuta ⇒ ripiego; file stato/direttive scritti dal
  diario e riletti da `DecisoreFile`), `ProPlusGoldenTest` (2 + 1 facoltativo), `ProPlusSettingsDialogTest` +1,
  `AutoplayTest` +2. `ContromosseTest`/`DelayToolsTest`: gli helper scrivono anche le direttive
  (`DecisoreRegole.direttive`).
- Verifica locale (Europe 1940 reale, seme 1): A/1 2 round 27 s, 4 ingressi da 4.500-6.800 caratteri (media 5.852 =
  ~1.460 token stimati), direttive delle regole senza tattiche; A/1 1 round con `--decisore Allies=file:...`
  (DIFENSIVA, Overlord UK in attesa, blocco terrestre e ritirata russi accesi): direttive applicate, 2 blocchi
  "lasciata" (non contati come blocchi), nessun ripiego.

#### Autoplay in CI (run 42513100896, commit 4db1abe, tutto verde) contro f4446c8 (run 42500350471) e 2853ee7 (run 42506232917)
Primo tentativo: `powershell-tests` fallito per il mock server Windows (scenario 9b "Mock server non pronto", flaky gia'
visto; il job era partito perche' il push aggiungeva `proplus/strategia/`) ⇒ build e autoplay saltati; "re-run failed
jobs" verde (attempt 2). Tutte le direzioni con decisore `regole` (strumenti spenti).

| Metrica | f4446c8 | 2853ee7 (3d-2) | 4db1abe (contratto) |
|---|---|---|---|
| VC Alleati R12, media delle 6 configurazioni Pro+ | 5.08 | 4.25 | 4.75 |
| VC Alleati R12 per partita (12 Pro+) | - | - | 4,4 / 4,6 / 6,5 / 6,5 / 4,4 / 6,3 (dev. std 1.06) |
| Russia (Mosca) caduta, partite Pro+ | n/d | 6/12 | 2/12 (R11, R12); Hard 1/2 |
| Strumenti di ritardo usati | - | si' | 0 in tutte le partite |
| Ingresso del decisore (288 file) | - | - | media 6.969 caratteri (~1.742 token), max 8.900 (~2.225) |
| Ripieghi sulle regole | - | - | 0 / 288 |

- VC Alleati R12: 4.75 contro 5.08 di f4446c8, differenza −0.33 con deviazione standard per partita 1.06 (errore
  della media su 12 partite ~0.3): **in linea entro la varianza**, non identico (le simulazioni dell'AI restano casuali).
  Rispetto al 3d-2 (+0.5 VC, Mosca cade 2/12 invece di 6/12) il peggioramento del 3d-2 sparisce con gli strumenti spenti.
- Cambi di piano: 2 (Alleati in D/1 e D/2, un seme ciascuno). Budget dell'ingresso rispettato con ampio margine.
- Hard identica: golden Hard, golden Pro+ e `DiaryNeutralityTest` verdi in CI.

### Step INTEGRAZIONE LLM — stratega LLM (Claude Code / chiave API / regole) (2026-11-08)

Decisione di Matteo: lo stratega LLM decide il COSA/PERCHE', il deterministico esegue; provider Claude Haiku 5.5.
Vedi "Stratega LLM" e "Come configurare lo stratega". Prima le due correzioni chieste dal report del contratto:
(a) tetto delle perdite di trasporti accettate per ALLEANZA PER ROUND sommando tutti gli sbarchi (`TettoTrasporti`,
test `TettoTrasportiTest`); (b) `powershell-tests` solo per modifiche sotto `proplus/ci/` e `proplus/dist/`.
- Classi nuove: `strategia/llm/*` (Modalita, Fornitore, ProfiloStratega, ClaudeCode, ClientApi, Http, Richiesta,
  Risposta, ErroreStratega, PromptStratega, UscitaLlm, Uso, Prezzi), `TettoTrasporti`, UI `StrategistPanel`, autoplay
  `TestQualita`; risorse `prompt-stratega-v1.md`, `prezzi-stratega.json`. Modificate: `DecisoreLlm` (da segnaposto
  a stratega vero), `Decisore` (`etichetta`, `NonDisponibile`), `Decisori` (modalita'), `Valutazione` (ripiego con
  avviso, riga "Stratega:", uso), `Direttive` (costanti pubbliche), `Strategie.json`, `TrasportiSbarco` (punto a),
  `ProPlusSettingsDialog`, autoplay `AutoplayOptions`/`AutoplayRunner`/`Riepilogo`/`RiepilogoGenerale`, workflow.
  **Nessuna classe Pro toccata** (Hard identica).
- Test nuovi (tutti con client/processi finti, nessuna rete): `StrategaLlmTest` (10: direttive applicate e scritte
  nel diario con costo, Fantasia nel prompt, errore/timeout ⇒ regole con avviso, risposta non JSON, piano non
  ammesso, Automatico con/senza Claude Code, nessuno stratega, tetto delle chiamate, partita senza scelta = regole),
  `StrategaComponentiTest` (19: corpo Anthropic con cache 1h/schema/senza temperature, DeepSeek/Groq JSON mode e
  temperatura, chiave rifiutata senza chiave nel testo, nuovo tentativo su 5xx, due timeout, credito/quota, ricerca
  di Claude Code, non collegato, comando headless, timeout, profilo/maschera/rimozione, variabile d'ambiente, import
  del file, prefissi, prompt fisso, schema strict, conversione, controllo offline, testo dell'uso),
  `TettoTrasportiTest` (2), `StrategistPanelTest` (5: prova connessione con chiave giusta/sbagliata, import +
  maschera + rimozione, salvataggio, stato rilevato), `ProPlusSettingsDialogTest` aggiornato, `AutoplayTest` +2
  (riepilogo dello stratega, test di qualita').
- Test in locale (sandbox, JDK 25 da apt): `:game-core:test` 3080 test, falliti solo `ContentDownloaderIntegrationTest`
  (rete della sandbox) e una volta `DiaryNeutralityTest.decisionsAreTheSameWithAndWithoutDiary` (acquisti di Hard con
  `Math.random`, nessun piano: verde rilanciato); golden Hard, golden Pro+ (`DecisoreRegole`) e
  `HardNeutralityGoldenTest` verdi; `:game-headed:test` 93, `:proplus-autoplay:test` 16, `:ai:test` 13 verdi.
  `spotlessApply` non eseguito (Maven Central 429 dalla sandbox; la CI non lo esegue).
- Verifica locale (Europe 1940 reale, A/1, 2 round, seme 1, `--decisore Allies=llm` SENZA chiave, 40 s): ogni round
  degli Alleati "Avviso del contratto: stratega non disponibile (nessuna chiave Haiku salvata): decidono le regole",
  riga "Stratega: regole - postura ...", partita completata; `qualita` senza chiave esce 0 senza chiamare. Nessuna
  chiamata reale a un LLM dalla sandbox (nessuna chiave qui): il primo uso vero e' l'autoplay in CI col secret.
- Ricerca di chiavi nel repo (pattern `sk-ant-api..-`, `gsk_`, `sk-` lunghi): nessuna.

#### Autoplay in CI (run 42526503915, commit b289818, tutto verde: Windows, test 8 min 36 s, 18 partite)
Secret `ANTHROPIC_API_KEY` presente ⇒ 14 partite a regole + 4 con lo stratega LLM (Claude Haiku via chiave API).

| Metrica | Valore |
|---|---|
| Test di qualita' (30 stati, Haiku, Fantasia 2) | JSON validi al primo colpo **30/30 (100%)**; limitate dai paletti 4/30 (13%); latenza media **3,7 s**; costo totale **$0,027** |
| Chiamate nelle 4 partite LLM | 48/48 risposte valide, **0 ripieghi**, 0 errori |
| Costo per partita (una alleanza LLM, 12 chiamate) | **$0,010-0,014** (in media $0,011) |
| Token per chiamata | ~16.900 (12.385 parte fissa letta dalla cache + ~3.400 stato + ~900 risposta) |
| Durata partita LLM | 273-471 s (a regole 240-370 s) |
| VC R12 Asse / Alleati, A/1 tutto regole (2 semi) | 8 / 3 |
| VC R12, Alleati LLM contro Asse A regole | 8 / 3 (entrambi i semi) |
| VC R12, Asse LLM contro Alleati 1 regole | 8 / 3 e 7 / 4 (media 7,5 / 3,5) |

- Comportamento dell'LLM: Alleati in RALLENTAMENTO 18 round su 24, operazioni anfibie **"attendi" 44 volte su 46**
  (Overlord quasi mai lanciato: nelle motivazioni Haiku legge `perdita_attesa_trasporti_stima` 22-87 TUV come oltre
  il "tetto di 30" e aspetta sempre; con "lancia" lo sbarco avverrebbe comunque solo se sicuro); strumenti di ritardo
  accesi spesso (blocco terrestre 21 round, blocco navale 7, caccia 6, ritirata 4). Asse LLM: OFFENSIVA 23/24, quasi
  nessuno strumento. Nessun cambio di piano. Limitazioni del test di qualita': operazioni non ancora attive al R1
  elencate dall'LLM (ignorate), strumenti chiesti per i Russians dall'Asse (ignorati).
- Giudizio: integrazione affidabile (100% JSON validi, nessun ripiego, costo ~1 centesimo per partita), ma l'effetto
  sul gioco e' nullo o non misurabile con 2 semi (stesse VC delle regole); la prudenza sugli sbarchi e' un difetto
  del prompt (vedi problemi aperti), non della parte deterministica. Non tarato.

### Step LLM-2 — ordini del turno, rischio per nazione, ordine dei turni nei prompt (2026-11-08)

Richiesta di Matteo dopo lo step INTEGRAZIONE LLM: decisione a due livelli (stratega per alleanza + ordini del turno
per nazione), rischio per nazione (schema v1.1), ordine dei turni e finestre di coordinamento nei prompt, tetto 100.
Vedi "Stratega LLM" (punti "Due livelli", "Rischio per nazione", "Prompt stratega v2") e `contratto-v1.md`.
- Classi nuove: `strategia/OrdiniTurno`, `strategia/llm/PromptOrdini`; risorsa `prompt-ordini-turno-v1.md`;
  `prompt-stratega-v1.md` → `prompt-stratega-v2.md`. Modificate: `Direttive` (v1.1, `applicaOrdini`, `testoOrdini`),
  `PianoAttivo` (rischio della nazione, direttive fuse), `Ingresso` (`ordiniTurno`, `salvaIstantanea`, un solo
  calcolatore TUV per ingresso), `Valutazione` (rischio effettivo, istantanea), `StatoMaggiore.aggiornaUltimo`,
  `Strategia.Parametri` (`ampiezza_rischio`, `nazioni_senza_ordini`; file dati), `DecisoreLlm` (catena comune,
  `ordini`), `Uso` (per livello, tetto 100), `UscitaLlm` (rischio per nazione, `controllaOrdini`), `ProPlusAi`
  (aggancio), `DiaryRecorder.nationOrders`, `StrategistPanel`, autoplay `Riepilogo`/`RiepilogoGenerale`/`TestQualita`,
  workflow (secondo test di qualita'). **Nessuna classe Pro toccata.**
- Test nuovi: `OrdiniTurnoTest` (9: fusione solo di bersagli/operazioni/tattiche della nazione con piano e postura
  ignorati, la nazione gioca i suoi ordini e le altre le direttive, rischio v1.1 nel `PianoAttivo`, errore ⇒ direttive
  dello stratega, Francia e nazioni senza PU senza chiamata, regole senza chiamata ma ingresso costruito, "cosa e'
  cambiato" con conquista e stack spostato, v1.1 con nazione/fronte sconosciuti, regole ancora v1, ampiezza 0 dal file
  dati), `StrategaComponentiTest` +4 (rischio v1.1 dalla risposta, prompt degli ordini corto con l'ordine dei turni,
  controllo offline degli ordini, uso per livello e tetto 100), `AutoplayTest` +2 (ordini e rischio medio nel
  riepilogo, test di qualita' degli ordini). Golden Hard, golden Pro+, `HardNeutralityGoldenTest`,
  `DiaryNeutralityTest` verdi.
- Verifica locale (Europe 1940 reale, seme 1): A/1 a regole 2 round 41 s (prima 40 s), file
  `ordini-ingresso-R*-*.json` per ogni nazione (~3.000 caratteri), tabella del rischio nel diario; `--decisore
  Allies=llm` senza chiave 1 round: "ordini del turno non disponibili (nessuna chiave Haiku salvata): valgono le
  direttive dello stratega" per ogni nazione alleata, partita completata.
- Test in locale: `:game-core:test` 3093 (fallito solo `ContentDownloaderIntegrationTest`, rete della sandbox),
  `:game-headed:test` 93, `:proplus-autoplay:test` 18, `:ai:test` 13 verdi. Ricerca di chiavi nel repo: nessuna.

#### Autoplay in CI (run 42531873047, commit bb83094, tutto verde: Windows, test, release, 18 partite)

| Metrica | Valore |
|---|---|
| Test di qualita' Stratega (30 stati, prompt v2) | JSON validi al primo colpo **30/30 (100%)**, limitate dai paletti 8/30 (27%), latenza media 3,9 s, $0,029 |
| Test di qualita' Ordini del turno (30 ingressi) | JSON validi al primo colpo **30/30 (100%)**, limitate 10/30 (33%), latenza media **1,9 s**, $0,012 |
| Chiamate nelle 4 partite LLM | Stratega 48/48, Ordini del turno 110/110 valide, **0 ripieghi** |
| Costo per partita (una alleanza LLM) | **$0,019-0,029** (media $0,023): Stratega $0,012 + Ordini del turno $0,011 |
| Chiamate per partita | Alleati 12 + 31 ordini (Francia esclusa, nazioni senza PU saltate), Asse 12 + 24 |
| Durata partita LLM | 292-512 s (regole 274-366 s) |
| VC R12 Asse / Alleati: A/1 regole | 6,5 / 4,5 (run precedente 8 / 3: varianza) |
| VC R12: Alleati LLM / Asse A regole | 8 / 3 (entrambi i semi) |
| VC R12: Asse LLM / Alleati 1 regole | 8 / 3 e 6 / 5 (media 7 / 4) |
| Sbarchi veri degli Alleati, A/1 regole vs Alleati LLM | 19 e 7 vs 4 e 13 |

- Rischio per nazione: usato poco (Germans 3,03-3,05 contro Italians 3,0; British 2,45-2,47 contro French 2,43-2,47);
  Alleati LLM con DIFENSIVA 4 round su 12 ⇒ rischio medio alleato ~2,45 contro ~3,05 delle regole.
- **Problema confermato**: le operazioni anfibie alleate restano "attendi" in quasi tutti i round, sia nelle direttive
  (44/46) sia negli ordini del turno (43/44 decisioni). Le motivazioni mostrano l'equivoco: Haiku usa "attendi" per
  "aspetta che flotta e scorta siano pronte", ma "attendi" blocca lo sbarco anche a flotta pronta (il motore con
  "lancia" raccoglie e sbarca solo quando trasporti e scorta bastano). Il chiarimento del prompt v2 su "lancia" non e'
  bastato. Proposta (non fatta, da decidere): nei due prompt definire "attendi" come "rinvio deliberato anche se tutto
  e' pronto (finta, attesa di un altro fronte)" e dire esplicitamente che l'attesa della flotta la gestisce gia' il
  motore con "lancia".
- Giudizio: integrazione a due livelli affidabile (100% JSON validi su entrambi i livelli, nessun ripiego), costo
  ~2-3 centesimi per partita con un'alleanza LLM (meno dei 5-10 attesi). Sul gioco l'LLM non migliora le regole con 2
  semi; per gli Alleati probabilmente peggiora (meno sbarchi, piu' DIFENSIVA). Non tarato.

### Step LLM-3 — "attendi" deliberato, dottrina, obiettivi nazionali, 4 semi + Sonnet (2026-11-09)

Richiesta di Matteo: "attendi" come rinvio deliberato con avviso dopo 3 round, dottrina nei due prompt, obiettivi
nazionali propri nell'ingresso, autoplay con 4 semi per le configurazioni LLM + 2 partite con Claude Sonnet 5.5. Vedi
"Stratega LLM" (punti "Prompt v3 / ordini v2" e "Modello alternativo") e "Autoplay in CI".
- Modificate: risorse `prompt-stratega-v2.md` → `v3`, `prompt-ordini-turno-v1.md` → `v2`, `prezzi-stratega.json`
  (Sonnet); `Ingresso` (`round_in_attesa`/`avviso`, `obiettivi_nazionali` in stato e ordini), `ClientApi` (modello
  alternativo, etichetta e prezzo per modello), `DecisoreLlm` (modello dalla proprieta' di sistema), autoplay
  `AutoplayOptions`/`AutoplayRunner` (`llm:MODELLO`), `RiepilogoGenerale` (confronto per configurazione), workflow.
  **Nessuna classe Pro toccata.**
- Test nuovi: `OrdiniTurnoTest` +2 (Overlord UK in attesa 3 round ⇒ avviso; obiettivi nazionali nei due ingressi),
  `StrategaComponentiTest` +2 (prompt v3/v2: rinvio deliberato, dottrina, niente "aspettare la scorta"; modello
  Sonnet chiesto, etichetta "Sonnet", prezzo $2/MTok), `AutoplayTest` (opzione `llm:MODELLO`, tabella di confronto).
  `:game-core:test` 3097 (fallito solo `ContentDownloaderIntegrationTest`, rete), `:game-headed:test`,
  `:proplus-autoplay:test`, `:ai:test` verdi; golden Hard e Pro+ identici.
- Verifica locale (Europe 1940 reale, A/1 regole, 2 round, 32 s): `obiettivi_nazionali` R2 Asse = Germania Control
  Caucasus 5 PU (manca Caucasus), Italia Roman Empire 5 PU (manca 1 tra Gibraltar ed Egypt); Alleati = USA Homeland 20
  e Defense Obligations 5 (tenuti), URSS Berlin 10 (manca Germany), Far East Reserves 9 (tenuto).

#### Autoplay in CI (run 42578913119, commit 5529383, verde al 3° tentativo)
Tentativo 1: `PlanLogisticsTest.theNeutralPlanBuysAsWithoutAStrategyFile` (acquisti di Hard con `Math.random`, instabile
noto); tentativo 2: HTTP 504 di GitHub sul download degli asset (`:game-headed:downloadAssets`); tentativo 3 verde
("re-run failed jobs", stesso commit). 24 partite. **Difetto del riepilogo**: `Riepilogo.parameters` toglieva il modello
dal decisore ("llm:claude-sonnet-5-5" → "llm") e la tabella per configurazione mescolava Haiku e Sonnet; corretto dopo
la run (il modello resta, si toglie solo il percorso dei file). Confronto ricalcolato partita per partita (media dei semi;
operazioni = decisioni di stratega + ordini del turno dell'alleanza LLM, Alleati per le regole):

| Configurazione | Partite | VC R12 Asse / Alleati | Sbarchi veri Asse / Alleati | Lancia / attendi / annulla | Posture (round) | $ per partita |
|---|---|---|---|---|---|---|
| A/1 regole (run 48) | 2 | 6,5 / 4,5 | 5,5 / 13,0 | 100 / 0 / 0 % | RALL 8, CONTR 11, OFF 5 | - |
| A/1 regole (run 49) | 4 | 7,0 / 4,0 | 4,2 / 6,8 | 100 / 0 / 0 % | RALL 18, CONTR 20, OFF 6, DIF 4 | - |
| Alleati Haiku v2 (run 48) | 2 | 8,0 / 3,0 | 7,5 / 8,5 | 2 / 97 / 1 % (90) | OFF 3, RALL 4, CONTR 9, DIF 8 | 0,027 |
| **Alleati Haiku v3** | 4 | 8,0 / 3,0 | 5,5 / 13,8 | 10 / 76 / 14 % (185) | OFF 10, RALL 9, CONTR 25, DIF 4 | 0,028 |
| **Alleati Sonnet v3** | 2 | 7,5 / 3,5 | 7,0 / 4,5 | 74 / 26 / 0 % (72) | OFF 3, RALL 17, CONTR 3, DIF 1 | 0,49 |
| Asse Haiku v2 (run 48) | 2 | 7,0 / 4,0 | 6,0 / 8,0 | - | OFF 21, CONTR 3 | 0,019 |
| **Asse Haiku v3** | 4 | 7,25 / 3,75 | 7,2 / 9,2 | - | OFF 46, CONTR 2 | 0,020 |

- Test di qualita' (Haiku, prompt v3 / ordini v2): stratega 30/30 JSON validi, limitate dai paletti 12/30 (40%), 4,0 s,
  $0,029; ordini 30/30, limitate 10/30, 1,8 s, $0,011. 412 chiamate nelle 10 partite LLM, 0 ripieghi.
- "attendi": Haiku v3 scende da 97% a 76% (+14% "annulla"), resta dominante; Sonnet v3 lancia nel 74% delle decisioni.
  DIFENSIVA: Haiku 8 → 4 round (v2 → v3), Sonnet 1.
- Risultato: nessuna configurazione LLM batte le regole. Alleati Haiku v3 8/3 in tutti e 4 i semi (regole 7/4);
  Sonnet 7,5/3,5 su 2 semi con meno sbarchi alleati (4,5) nonostante "lancia". Costo Sonnet ~17 volte Haiku
  ($0,49 contro $0,028 per partita, 2 livelli). Varianza alta, non tarato.

### Step CONFRONTO CONTRO HARD — Pro+ contro la Hard originale (2026-11-09)

Decisione di Matteo dopo LLM-3: opzione (a), niente altri interventi sui prompt, stratega LLM sperimentale (default
del pannello: Solo regole). Prima di altri sviluppi la misura che conta: Pro+ e' piu' forte della Hard originale? Gli
autoplay precedenti mettevano Pro+ contro Pro+ (risultati dei due lati confusi). **Nessun cambio al comportamento
dell'AI** (nessuna classe Pro o Pro+ di gioco toccata; golden Hard e Pro+ identici).
- **Test instabili resi deterministici** (`PlanLogisticsTest.theNeutralPlanBuysAsWithoutAStrategyFile`,
  `DiaryNeutralityTest`). Causa: `ProPurchaseUtils.randomizePurchaseOption` sceglie con `Math.random` (non
  seminabile) da una `HashMap` con chiavi `ProPurchaseOption` (hash d'identita': anche l'ordine delle opzioni cambia
  tra due esecuzioni). Soluzione, solo nei test: `SeededPurchaseChoice` (test di game-core) ritrasforma una volta per
  JVM `ProPurchaseUtils` con un Advice di Byte Buddy (gia' nel classpath dei test tramite Mockito; `AgentBuilder` con
  `disableClassFormatChanges` + `RETRANSFORMATION`, agente caricato a runtime con `ByteBuddyAgent.install()`): dentro
  `SeededPurchaseChoice.with(seme, ...)` la scelta usa un `Random(seme)` e scorre le opzioni ordinate per regola di
  produzione, con gli stessi pesi dell'originale (efficienza / totale, primo limite cumulato >= numero); fuori da
  `with`, o su un altro thread, gira il metodo originale. I test non sono indeboliti, anzi: `DiaryNeutralityTest`
  confronta SEMPRE gli acquisti (prima solo quando due replay senza diario coincidevano, con fallimento dopo 4
  tentativi) e ora anche il replay completo; `theNeutralPlanBuysAs...` confronta gli acquisti di N e senza file con lo
  stesso seme. Controllo che il gancio sia attivo: `choicesOfLastRun() > 0` nei due test che dipendono dalla scelta
  casuale (con il piano A gli acquisti seguono gli ordini del piano e non fanno scelte casuali: 0). Locale: 6
  ripetizioni consecutive verdi dei due test.
- Autoplay: modalita' `[confronto]` (vedi "Autoplay in CI"), `tuv_perso` nel riepilogo, `ConfrontoHard` nel
  riepilogo generale. File: workflow `proplus-autoplay.yml` (input `modalita`, matrice) e `proplus-release.yml`
  (condizione `[confronto]`), autoplay `Riepilogo`, `RiepilogoGenerale` (5 helper resi package-private),
  `ConfrontoHard` (nuovo), `AutoplayTest` (+1: sezione e verdetto); test game-core `SeededPurchaseChoice` (nuovo),
  `PlanLogisticsTest`, `DiaryNeutralityTest`.
- Test locali (JDK 25 da apt): `:game-core:test` 3097 (fallito solo `ContentDownloaderIntegrationTest`, rete della
  sandbox), `:ai:test` 13, `:game-headed:test` 93, `:proplus-autoplay:test` 19 verdi. Verifica breve (Europe 1940
  reale, 2 round, seme 1): Hard/Hard 38 s, Asse Pro+ A / Alleati Hard 31 s, Asse Hard / Alleati Pro+ 1 40 s, sezione
  "Confronto contro Hard" scritta correttamente.

#### Autoplay in CI (run 42605879121, commit d4109aa, tutto verde al 1° tentativo: test, release, 28 partite)
Modalita' `[confronto]`, 12 round, semi 1-4, rischio Equilibrato; nessuna partita fallita, nessuna vittoria entro R12.
I test resi deterministici sono passati in CI. VC R12 = Asse / Alleati, media (min-max) sui 4 semi; Δ = lato che cambia
contro lo stesso lato in Hard vs Hard; rapporto TUV = perso dal nemico / perso dal lato.

| Configurazione | VC R4 | VC R8 | VC R12 | Reddito fine | Sbarchi veri A / Al | Lato: Δ VC R12 | Rapporto TUV (rif.) | Verdetto |
|---|---|---|---|---|---|---|---|---|
| 1 Hard / Hard | 5 / 6 | 6,25 / 4,75 | 6,25 (6-7) / 4,75 (4-5) | 69 / 92 | 3,5 / 23 | - | Asse 1,27, Alleati 0,80 | riferimento |
| 2 Asse Pro+ A / Hard | 5 / 6 | 5,25 / 5,75 | 3,75 (3-5) / 7,25 | 44 / 121 | 3,25 / 27 | Asse −2,5 (ds 1,0) | 0,96 | **piu' debole** |
| 3 Asse Pro+ D / Hard | 4,75 / 6,25 | 6 / 5 | 5,5 (3-7) / 5,5 | 58 / 109 | 6,75 / 22 | Asse −0,75 (ds 1,7) | 1,19 | non distinguibile |
| 4 Hard / Alleati Pro+ 1 | 5,25 / 5,75 | 7 / 4 | 7,5 / 3,5 (3-5) | 98 / 66 | 6,75 / 12 | Alleati −1,25 (ds 1,0) | 0,73 | **piu' debole** |
| 5 Hard / Alleati Pro+ 2 | 5 / 6 | 6 / 5 | 7 / 4 (3-5) | 86 / 82 | 4,25 / 13 | Alleati −0,75 (ds 0,8) | 0,77 | **piu' debole** |
| 6 Asse Pro+ Haiku / Hard | 5 / 6 | 6,75 / 4,25 | 7 (6-8) / 4 | 77 / 89 | 6,5 / 22 | Asse +0,75 (ds 0,8) | 1,13 | piu' forte (al limite) |
| 7 Hard / Alleati Pro+ Haiku | 5,25 / 5,75 | 6 / 5 | 7 / 4 (4-4) | 89 / 85 | 5 / 15 | Alleati −0,75 (ds 0) | 0,90 | **piu' debole** |

- Risposte (piani insieme): **Asse Pro+ regole (A+D, 8 partite) piu' debole di Hard**: VC R12 4,63 (3-7) contro 6,25
  (6-7), Δ −1,63, rapporto TUV 1,07 contro 1,27, reddito finale −11/−25. **Alleati Pro+ regole (1+2, 8 partite) piu'
  deboli di Hard**: VC 3,75 contro 4,75, Δ −1, rapporto TUV 0,75 contro 0,80, sbarchi veri 12-13 contro 23 della Hard.
  **Asse Pro+ Haiku**: VC 7 contro 6,25 (Δ +0,75, appena oltre la soglia 0,68), ma rapporto TUV peggiore (1,13 contro
  1,27): al massimo pari, non una vittoria netta. **Alleati Pro+ Haiku**: 4 contro 4,75, piu' deboli.
- Indizio forte (osservazione, non verificato con un esperimento): con lo **stesso piano A**, Haiku tiene l'Asse in
  OFFENSIVA 12 round su 12 e chiude a 7 VC; le regole passano a RALLENTAMENTO per 3-6 round su 12 e chiudono a 3,75 (e
  reddito 44 contro 77). La postura RALLENTAMENTO / gli strumenti di ritardo delle regole sembrano costare all'Asse.
  Per gli Alleati il limite principale e' negli sbarchi: la Hard sbarca quasi il doppio di Pro+ (23 contro 12-15).
- Costo LLM: Asse Haiku $0,019-0,024 per partita, Alleati Haiku $0,026-0,028; 0 ripieghi. Durate: Hard/Hard 6-7 min,
  Pro+ 3-8 min, LLM 5-10 min.
- Limiti: 4 semi (le simulazioni dell'AI restano casuali, quindi stesso seme ≠ stessa partita); verdetto = indice
  semplice sulle VC finali, non un test statistico; nessuna vittoria entro R12 in nessuna configurazione.

### Step ABLAZIONE — quali componenti Pro+ costano VC (2026-11-09)

Richiesta di Matteo dopo il confronto contro Hard: misurare, non migliorare. **Nessuna correzione al comportamento di
Pro+, nessuna taratura**: solo interruttori on/off con default invariato (vedi "Ablazione (step ABLAZIONE)") e la
modalita' autoplay `[ablazione]`. Log della run 42605879121 (d4109aa) archiviati prima del push (`autoplay.zip` della
release `autoplay-latest`, sha256 `6cfa12c5...9e89b8a`, 28 partite con `decisioni.jsonl`) e analizzati con script
nella sandbox (non committati).

#### Fase 1a — Asse Pro+ piano A (4 partite contro Hard): il RALLENTAMENTO non e' la causa
- **Chi lo fa scattare**: `Contromosse.statoStrategico`, ramo "corsa pari + piano nemico letto > 50%". La corsa e'
  sempre "pari" perche' la misura degli Alleati (Germany + Southern Italy tenute) vale 0 per tutta la partita ⇒
  "mai"; quella dell'Asse e' "mai" appena la tendenza VC su 3 round e' <= 0. Quindi RALLENTAMENTO = **Asse fermo da 3
  round** con lettura > 50%. Round: seme 1 R2, R6-7, R10-12 (6); seme 2 R10-12 (3); seme 3 R10-12 (3); seme 4 R7-12 (6):
  18 round su 48. Lettura al momento: 0,51-0,80 (piano 2 nei semi 1-2, piano 1 nei semi 3-4). Contro-obiettivi (peso 8):
  Egypt, Malta, 91/92 SZ (piano 2 letto), 104/110 SZ (piano 1 letto).
- **Cosa cambia in concreto** (con le regole RALLENTAMENTO aggiunge SOLO contro-obiettivi: gli strumenti di ritardo sono
  gia' spenti dal decisore a regole, gli acquisti non leggono la postura, solo DIFENSIVA toglie la quota del piano):
  16 attacchi valutati sui contro-obiettivi, 4 eseguiti (Egypt ×2, 110 SZ ×2), tutti vinti, swing reale +66 TUV; 12
  scartati (9 sotto la minima). Attacchi per round: 6,3 in RALLENTAMENTO contro 6,6 in OFFENSIVA, swing reale 20 contro
  20,4 per round. PU avanzati: 3 in 36 turni (OFFENSIVA 4 in 60): nessun risparmio. Acquisti R7-R12 (48 turni):
  stesso mix di Hard (fanteria 76% contro 77%), ma 1.674 PU spesi contro 2.031 perche' il reddito e' piu' basso.
- **Dove l'Asse perde davvero**: TUV netto delle battaglie dell'Asse per partita, R1-4 / R5-8 / R9-12: Hard +155 / +90 /
  +122; Pro+ A +89 / +79 / +75; Haiku (stesso piano A) +165 / +41 / +110. Il divario nasce in **R1-4**, prima di
  qualunque RALLENTAMENTO (semi 2 e 3: reddito gia' in calo da R5-R8 con postura OFFENSIVA). R1 Germania: Pro+ divide
  gli aerei tra 110 SZ e 111 SZ (entrambe flotta britannica) in 3 semi su 4, con 110 SZ a 63-64% in 2 semi; Hard
  concentra tutto su una zona (100%) in 4 su 4, Haiku divide in 1 su 4. Swing R1-2 su 110+111 SZ: Hard +199, Pro+ +51,
  Haiku +129. Cause sospette: obiettivo del piano "flotta British" (peso 10, fase R1-2: ogni zona con navi UK diventa
  obiettivo) + rischio Ovest +1 (Audace: minima 52). Da qui le config 3 e 3b (scelte con Matteo).
- Righe di diario mancanti: nessuna per 1a.

#### Fase 1b — Alleati Pro+ (piano 1 e 2, 4 partite ciascuno, contro Asse Hard): sbarchi bloccati per motivo
Sbarchi del combattimento (ultimo stato per round/nazione/bersaglio), totale sui 4 semi:

| Motivo | Piano 1 | Piano 2 | Hard Alleati (config 1) |
|---|---|---|---|
| eseguiti | 43 | 39 | 81 |
| trasporti dopo lo sbarco (`TrasportiSbarco`, Pro+) | 94 | 108 | - |
| regola trasporti di Hard (`transports_exposed`) | - | - | 51 |
| testa di ponte (`bridgehead_other_target` 20 / `bridgehead_not_held` 4) | 24 | 1 | - |
| scramble (Hard Beta) | 8 | 11 | - |
| strafe anfibio Pro+ | 6 | 7 | - |
| soglie Pro+ (win max >= 65 di Hard ma < minima Pro+) | 1 | 0 | - |
| tetto 30 TUV per alleanza | **0** | **0** | - |
| regole di Hard (sotto la minima, unita' insufficienti, basso valore...) | 309 | 426 | 392 |

Operazioni anfibie bloccate (turni): piano 1 **scorta insufficiente 25** (Overlord USA 23), trasporto vuoto fermo 8,
nessuna rotta 4, bersaglio troppo forte 2; piano 2 scorta insufficiente 30 (Rinforzi Egitto 15, Torch 13, Overlord 2),
nessuna rotta 4. Sbarchi veri (riepilogo): piano 1 British 35 + Americans 12, piano 2 20 + 30, Hard 55 + 38.
- **Tetto 30 TUV: 0 casi per costruzione**: con le regole la perdita accettata delle direttive e' 0 e il tetto si
  applica solo se > 0.
- **Blocco principale: la regola Pro+ dei trasporti dopo lo sbarco** (perdita attesa mediana 7 TUV contro guadagno
  2,1-2,7; bersagli piu' scartati: Denmark, Morocco, Algeria, Norway, Greece, quasi tutti NON obiettivi del piano: 89/94
  e 105/108). Secondo blocco: **soste sicure / scorta** (Overlord USA ferma 23 turni). Testa di ponte terzo (24 casi,
  solo piano 1). Logistica del piano: effetto indiretto, non attribuibile al singolo sbarco dai log.
- **Righe di diario mancanti**: per gli sbarchi scartati da `TrasportiSbarco` il diario non scrive cosa avrebbe deciso la
  regola di Hard (0,75 × swing nemico contro valore dello sbarco): con i numeri di Pro+ si puo' solo dire che Hard li
  terrebbe con certezza in 2 casi su 202; gli altri sono indeterminati. Per contarli servirebbe una riga
  "regola di Hard: 0,75 × X vs Y" accanto a `trasporti_dopo_sbarco`.

#### Fase 2 — interruttori
Vedi "Ablazione (step ABLAZIONE)". Esistevano gia' solo i default "tutto acceso" (nessun interruttore per componente);
gli strumenti di ritardo erano spenti dal decisore a regole ma senza interruttore. **Nessuna classe Pro toccata.**
File: nuovi `ai/proplus/Ablazione`, test `ai/pro/NudoHardTest`, `ai/proplus/strategia/AblazioneTest`, autoplay
`ConfrontoAblazione`; modificati `ProPlusTuning`, `ProPlusAi`, `PianoAttivo`, `Contromosse`, `OperazioniAnfibie`,
`TettoTrasporti`, autoplay `AutoplayOptions`/`AutoplayRunner`/`Riepilogo`/`RiepilogoGenerale`, workflow
`proplus-autoplay.yml` (modalita' ablazione) e `proplus-release.yml` (`[ablazione]`), test `ContromosseTest` +1,
`DelayToolsTest` +1, `AutoplayTest` +2.

#### Fase 3 — autoplay di ablazione (run 42622705022, commit 304a14a, tutto verde al 1° tentativo: test, release, 60 partite)
12 round, Equilibrato, semi 1-6, solo regole, nessuna partita fallita, nessuna vittoria entro R12. VC R12 del lato che
cambia, media (min-max), ds sui 6 semi; Δ Hard = contro lo stesso lato in Hard vs Hard; Δ attuale = contro lo stesso
lato con tutto acceso (stesso piano). Rumore di Hard vs Hard: Asse 6 (4-8) ds 1,4, Alleati 5 (3-7) ds 1,4.

| Configurazione | VC R12 lato | Δ Hard | Δ attuale | Reddito fine lato | TUV perso Asse / Alleati | Sbarchi veri lato | Round RALL. |
|---|---|---|---|---|---|---|---|
| 8 Hard / Hard | A 6 / Al 5 | - | - | A 70 / Al 96 | 816 / 952 | A 4 / Al 26 | - |
| 1 Asse Pro+ A | 4,5 (2-7) ds 1,8 | −1,5 rumore | - | 48 | 1007 / 1069 | 3,3 | 2,7 |
| 2 A senza rallentamento | 5,33 (1-7) ds 2,3 | −0,67 rumore | +0,83 rumore | 60 | 957 / 1051 | 3,2 | 0 |
| 3 A senza rischio_fronte | 6,5 (4-8) ds 1,6 | +0,5 rumore | **+2 (costa)** | 80 | 762 / 940 | 5,2 | 1,7 |
| 3b A senza bersagli_flotta | 5,83 (2-8) ds 2,1 | −0,17 rumore | +1,33 rumore | 68 | 914 / 1018 | 6,7 | 2,2 |
| 4 Asse nudo | 4,5 (3-6) ds 1,2 | **−1,5 "piu' debole"** | 0 | 46 | 948 / 1061 | 3,7 | 0 |
| 5 Alleati Pro+ 1 | 4,33 (3-6) ds 1,2 | −0,67 rumore | - | 79 | 771 / 992 | 11 | 4,7 |
| 6a 1 senza trasporti_sbarco | 4 (3-5) ds 0,6 | −1 rumore | −0,33 rumore | 85 | 879 / 1018 | 24 | 5,2 |
| 6b 1 senza soste_sicure | 3,67 (3-5) ds 0,8 | −1,33 "piu' debole" | −0,67 rumore | 75 | 684 / 941 | 16 | 4,7 |
| 7 Alleati nudo | 4,67 (3-7) ds 1,4 | −0,33 rumore | +0,33 rumore | 97 | 853 / 1122 | 29 | 0 |

Effetto dei componenti (VC acceso − spento), dal piu' dannoso al piu' utile: Asse rischio_fronte **−2,00 costa**;
Asse bersagli_flotta −1,33 rumore; Asse rallentamento −0,83 rumore; Alleati trasporti_sbarco +0,33 rumore; Alleati
soste_sicure +0,67 rumore. Strumenti di ritardo e tetto trasporti non misurati in partita: con le regole sono gia'
spenti / senza effetto (perdita accettata 0).
- **Rischio per fronte**: unico componente che costa oltre il rumore. Senza modificatori (ogni fronte Equilibrato)
  l'Asse con piano A chiude a 6,5 VC (Hard 6) con reddito 80 contro 48 e TUV perso 762 contro 1007. Coerente con la Fase
  1a: con Ovest +1 (Audace, minima 52) la Germania al R1 manda meno unita' su France (80-93% contro 88-100%) e aggiunge
  Normandy (76-81%) in 5 semi su 6.
- **Correzione della Fase 1a**: con 6 semi anche Hard divide gli aerei tra 110 e 111 SZ al R1 (semi 1, 4, 6 di Hard vs
  Hard: 110 al 68-71%), quindi la divisione da sola non e' una differenza di Pro+; la differenza di Pro+ A al R1 e'
  France a desiderata piu' bassa + Normandy (rischio Ovest +1). Il bersaglio "flotta British" spento vale +1,33 VC ma
  dentro il rumore (ds 2,1).
- **RALLENTAMENTO**: spento +0,83, rumore: conferma la Fase 1a (non e' la causa).
- **Alleati**: nessun componente misurato esce dal rumore. Senza `trasporti_sbarco` gli sbarchi veri raddoppiano (24
  contro 11) ma le VC non cambiano (4 contro 4,33) e il TUV perso alleato sale di 26. Senza `soste_sicure` 3,67
  (−0,67 da Pro+ attuale, rumore; −1,33 da Hard vs Hard, appena oltre la soglia).
- **Pro+ nudo Asse segnalato "piu' debole" di Hard** (4,5 contro 6, soglia 1,3 = ds media). Verifiche fatte: (1) codice
  di `ProPlusAi` con `piano` spento: nessuna operazione, rientro, strumento o acquisto Pro+ (PianoAttivo vuoto); (2) nei
  6 diari nudo nessuna riga di comportamento Pro+ (0 righe "tenuto da Pro+", mix del piano, guarnigione, operazioni,
  minaccia reale); (3) attacchi tedeschi del R1 nudo dello stesso tipo di Hard vs Hard (France 92-96%, Southern France,
  Yugoslavia, flotta UK divisa o concentrata, Normandy in 1 seme su 6 come in Hard 2 su 6), diversi da Pro+ A (France
  80-93% + Normandy 5 su 6); (4) `NudoHardTest`: 0 risposte diverse da Hard. Divergenza tardiva (VC R4 4,5 contro 4,33,
  R8 5,33 contro 5,83). Welch: Δ 1,5 su errore 0,75 ≈ 2 errori standard, 1 confronto su 9: compatibile col rumore, ma
  **non escluso**. Alleati nudo: −0,33, rumore. Per chiudere servono piu' semi (es. 12) di nudo e Hard vs Hard.

### Step CONFERMA — nudo = Hard? il rischio per fronte costa? (2026-11-09)

Solo misura (nessun comportamento di Pro+ o Hard toccato): modalita' autoplay `[conferma]` e sezione statistica
`ConfrontoConferma` (vedi "Autoplay in CI"). File: workflow `proplus-autoplay.yml` / `proplus-release.yml`, autoplay
`ConfrontoConferma` (nuovo), `RiepilogoGenerale` (1 riga), `AutoplayTest` +1 (22 test verdi in locale).
- **Codice equivalente per il pooling** (verificato con `git diff d4109aa 304a14a`): tra le due run precedenti cambiano
  solo file `ai/proplus/` dell'ablazione, ogni ramo nuovo scatta solo con un componente spento; nessuna classe `ai/pro`
  toccata; 5330871 cambia solo il modulo autoplay. Quindi "Pro+ A" (confronto + ablazione) e "Hard vs Hard" sono
  sommabili; nudo e senza rischio_fronte esistono solo dall'ablazione.

#### Autoplay in CI (run 42636636143, commit 5330871, tutto verde al 1° tentativo, 48 partite, nessuna fallita)
Lato Asse, VC R12 media ± ds [errore standard]; intervalli al 95% t di Welch.

| Configurazione | Solo semi nuovi (101-112) | Aggregato (con run 42605879121 + 42622705022) |
|---|---|---|
| a Hard vs Hard | 6,00 ± 1,54 [0,44], n 12 | 6,05 ± 1,33 [0,28], n 22 |
| b Pro+ nudo | 6,58 ± 1,00 [0,29], n 12 | 5,89 ± 1,45 [0,34], n 18 |
| c Pro+ A | 6,00 ± 1,21 [0,35], n 12 | 5,18 ± 1,59 [0,34], n 22 |
| d A senza rischio_fronte | 6,50 ± 0,67 [0,19], n 12 | 6,50 ± 1,04 [0,25], n 18 |

| Differenza | Solo nuovi: Δ VC [IC 95%] | Aggregato: Δ VC [IC 95%] | Aggregato: Δ reddito [IC 95%] |
|---|---|---|---|
| b − a (nudo − Hard) | +0,58 [−0,52, +1,69] | −0,16 [−1,06, +0,74] | −4,0 [−16,3, +8,3] |
| c − d (rischio per fronte acceso − spento) | −0,50 [−1,34, +0,34] | **−1,32 [−2,17, −0,47]** | **−18,1 [−30,0, −6,3]** |
| d − a | +0,50 [−0,53, +1,53] | +0,45 [−0,30, +1,21] | +5,7 [−3,8, +15,1] |
| c − a | 0,00 [−1,17, +1,17] | −0,86 [−1,76, +0,03] | **−12,5 [−23,5, −1,4]** |

- **Nudo = Hard: si'.** Il −1,5 dell'ablazione non si ripete: sui semi nuovi nudo e' anzi sopra Hard (+0,58), aggregato
  −0,16 con intervallo ±0,9 attorno allo 0. Nessun indizio di bug negli agganci; non indagato nei diari (l'intervallo
  non esclude lo 0).
- **Rischio per fronte: incerto.** Sui semi nuovi −0,50, intervallo che include lo 0; nell'aggregato −1,32 con intervallo
  che esclude lo 0, ma l'aggregato e' trascinato dai 6 semi dell'ablazione (−2,0), cioe' dalla run che ha fatto nascere
  il sospetto (stima gonfiata dalla selezione). Stima onesta: costo tra 0 e ~1,3 VC, piu' probabile intorno a 0,5. Per
  confermare un costo di 0,5 VC servono ~60 semi per configurazione (ds ~1).
- **Eterogeneita' tra run (dubbio aperto)**: le configurazioni Pro+ Asse cambiano molto tra run con lo stesso codice,
  Hard vs Hard no. Nudo: ablazione 4,5 (semi 1-6) → conferma 6,58 (semi 101-112), circa 3,6 errori standard; Pro+ A:
  confronto 3,75 (semi 1-4) e ablazione 4,5 → conferma 6,0; Hard vs Hard 6,25 / 6,0 / 6,0. Lo stesso seme non ripete la
  partita (seme 1-4 di Pro+ A: 5/4, 3/6, 3/2, 4/4 tra confronto e ablazione). Causa non trovata (semi bassi, carico dei
  runner o caso): finche' non e' chiarita, i confronti validi sono quelli dentro la stessa run con gli stessi semi, e qui
  nessuna differenza esce dal rumore.

### Step VARIANZA — perche' la stessa configurazione cambia tra run (2026-11-09)

Solo misura (nessun comportamento di Pro+ o Hard toccato). File: workflow `proplus-autoplay.yml` / `proplus-release.yml`
(`[varianza]`), autoplay `Tempi` e `ConfrontoVarianza` (nuovi), `AutoplayRunner` (tempo di ogni passo), `RiepilogoGenerale`
(1 riga), `AutoplayTest` +1 (23 verdi in locale). Verifica locale: partita nudo da 1 round con `tempi` nel riepilogo.

#### Analisi statica
- **Tempo: nessuna dipendenza che cambi una decisione.** `AbstractProAi` (149, 178, 193) misura il tempo solo per log e
  diario. `ConcurrentBattleCalculator`: il tempo di copia dei dati (riga 153, `getThreadsToUse` 107-125: 1 thread se la
  copia supera 20 s, altrimenti processori e memoria) decide solo **quanti thread** si dividono le simulazioni; il loro
  numero totale e' fisso (`RunCountDistributor`, riga ~195), quindi cambia solo quale flusso casuale le genera.
  `calculate` aspetta sempre i dati (`waitForGameDataReady`, 92-104); il ramo con 0 risultati (riga ~191) scatta solo
  se i dati non sono impostati, non per tempo. Nessun timeout, `sleep` o limite per mossa nelle classi `ai/pro` e
  `ai/proplus` fuori dal codice LLM. Runner: unico limite `--minuti` 25 (`AutoplayRunner` ~137), mai scattato (tutte le
  partite delle 4 run "completata", 12 round).
- **Seme**: `AutoplayRunner.seedDice` (267-290) sostituisce solo la sorgente dei **dadi di gioco** con
  `new Random(seme).nextInt(max)`, uguale in [confronto], [ablazione], [conferma], [varianza]. Non coperti: simulazioni
  di battaglia dell'AI (calcolatore non seminato, un flusso per thread), `Math.random` negli acquisti
  (`ProPurchaseUtils.randomizePurchaseOption`) e nella politica di Hard, ordine di `HashMap`/`HashSet` con hash
  d'identita' e UUID casuali delle unita'. Verificato: i semi piccoli e consecutivi non danno dadi simili (`nextInt(6)`
  dei semi 1-6 e 101-112 diversi dal primo tiro; solo il primo `nextDouble` e' quasi uguale, non usato).
- **Percorsi solo-Pro+ fuori dal tuning**: nessuno nelle classi `ai/pro` (`reportRealThreatDefense` dietro
  `realEnemies`, vuoto con nudo; nessun controllo `instanceof ProPlusTuning`); `ProPlusAi` con `piano` spento non chiama
  operazioni, rientro, strumenti, caccia, acquisti delle operazioni, stato maggiore. Tutti i metodi di `ProPlusTuning`
  senza piano tornano al valore di Hard (anche `warDecision`, `minimumGarrisons`, `attackPriorityPlanBonus`,
  `dropsLandAttack`, `heldUnits`).
- **Ambiente delle run passate** (API dei job): tutte `ubuntu-latest`, max-parallel 6, matrice **a blocchi per
  configurazione** (es. ablazione: Hard vs Hard per ultima, 13:14-14:19); la run [confronto] aveva in coda le partite LLM.
  Durate medie per configurazione simili (Pro+ 312-397 s, Hard vs Hard 354-402 s), correlazione durata/VC dell'Asse Pro+
  nelle 3 run −0,15. Modello di CPU dei job passati non ricavabile (log non pubblici).

#### Autoplay in CI (run 42650606455, commit 499df34, tutto verde al 1° tentativo, 30 partite)

| Gruppo | n | VC R12 Asse ± ds | IC 95% | Durata (s) |
|---|---|---|---|---|
| Hard vs Hard, semi 1-6 | 6 | 6,17 ± 0,98 | 5,14-7,20 | 277 |
| Hard vs Hard, semi 101-106 | 6 | 5,33 ± 1,37 | 3,90-6,77 | 349 |
| nudo, semi 1-6 | 6 | 4,67 ± 2,42 | 2,13-7,21 | 344 |
| nudo, semi 1-6, replica | 6 | 5,67 ± 1,21 | 4,40-6,94 | 327 |
| nudo, semi 101-106 | 6 | 4,50 ± 2,07 | 2,33-6,67 | 307 |

- Effetto dei semi (101-106 − 1-6): Hard −0,83 [−2,39, +0,72], nudo −0,17 [−3,08, +2,74]: **nessuno**. Stesso seme
  giocato due volte: differenza media 2,33 VC, r −0,05 (IC −0,83/+0,80): il seme dei dadi **non fissa l'esito**.
- Replica (stessi semi, stessa run): +1,00 [−1,59, +3,59]. nudo − Hard: −1,50 [−4,05, +1,05] (semi 1-6), −0,83
  [−3,14, +1,47] (101-106).
- Durata e VC: r −0,54 (nudo), −0,46 (tutte); con il tempo medio del turno alleato r −0,63, con quello dell'Asse −0,44:
  piu' compatibile con causa inversa (Asse in difficolta' ⇒ Alleati con piu' unita' e calcoli piu' lunghi) che con un
  limite di tempo, che nel codice non c'e'. Macchine: 6 modelli di CPU (EPYC 7763/9V74/9V45, Xeon 8370C/8573C/6973P),
  4 processori ciascuna; durata media per CPU 207-431 s. Nudo sulle CPU vecchie (7763, 8370C) 3,71 VC (7 partite) contro
  5,73 sulle nuove (11); Hard vs Hard 5,67 contro 5,78: segnale solo su nudo, campione piccolo, nessun meccanismo nel
  codice.
- **Tutte le run insieme** (Asse, VC R12): Hard vs Hard 34 partite 5,94 ± 1,28, cinque gruppi **omogenei** (test di
  permutazione p 0,79). Nudo 36 partite 5,42 ± 1,75, cinque gruppi **eterogenei** (p 0,03) e piu' dispersi di Hard
  (p 0,047). nudo − Hard: −0,52 [−1,25, +0,20]. Scelte della Germania al R1 uguali (34 contro 36 partite: France e
  Yugoslavia 100/100%, Southern France 91/94%, 111 SZ 74/75%, 110 SZ 65/72%, Normandy 41/42%, Baltic States 32/17% =
  guerra casuale di Hard al R1).
- **Conclusione**: esclusi l'effetto semi (misurato) e un limite di tempo (codice). Le differenze tra run sono in gran
  parte **caso**: un esito di una partita ha ds ~1,3-1,8 VC e gruppi da 4-6 semi oscillano di ±1,5 VC. Resta un dubbio
  non spiegato: nudo e' piu' variabile di Hard ed eterogeneo tra gruppi (p 0,03-0,05, con piu' test fatti) e piu'
  debole sulle CPU vecchie, pur avendo le stesse risposte del tuning e le stesse scelte al R1. Ipotesi aperta: una
  differenza nei round successivi non coperta da `NudoHardTest` (che controlla un solo turno), oppure ancora il caso.
- **Indicazione pratica**: confrontare configurazioni solo **nella stessa run**, con la matrice mescolata, mai con
  riferimenti di run diverse; repliche dello stesso seme non servono (il seme non fissa la partita). Semi per
  configurazione per vedere una differenza vera con un test al 5% e potenza 80% (ds 1,5): 1 VC ⇒ ~35; 0,5 VC ⇒ ~140.

### Step PROVA DI VALORE — due operazioni congiunte scritte a mano (2026-11-09)

Prova di valore del coordinamento d'alleanza prima della versione generale (OC-1): Egitto (GER apre con gli aerei, ITA chiude)
e Francia (USA sbarca per primi in Normandy Bordeaux, UK completa), sopra Pro+ nudo, accese solo con l'interruttore. Vedi
"Operazioni congiunte (step PROVA DI VALORE)" (verifiche di regola, dati, meccanica, contatore) e la modalita' `[prova]`.
File: `ai/proplus/OperazioneCongiunta`, `OperazioniCongiunte`, `ControlloTuning` (nuovi), `ProPlusTuning` (risposte
dell'operazione marcate, `unwrap`, `holdForOperation`, `holdCombat`, `combatHeldUnits`), `ProPlusAi` (aggancio in acquisto,
combattimento, non combattimento; contatore salvato), `DiaryRecorder.jointOperation`, `OperazioniAnfibie` (solo `unwrap`);
`ai/pro/ProTuning.combatHeldUnits` + `ProMyMoveOptions.removeUnits` + 1 riga in `ProCombatMoveAi` (vuoti per Hard); risorsa
`proplus/strategia/operazioni-congiunte.json`; autoplay `--operazione`, `Monitor`/`Riepilogo` (stato, contatore, bersagli),
`ConfrontoProva` (nuovo), `RiepilogoGenerale` (etichetta + sezione); workflow `[prova]` (140 partite, max-parallel 20).
- Test locali (JDK 25 da apt): `:game-core:test --tests 'games.strategy.triplea.ai.*'` + `:proplus-autoplay:test` +
  `HeadedPlayerTypesTest`: 512 test, 0 falliti (golden di Hard `HardPriorityGoldenTest`, `HardNeutralityGoldenTest`,
  `ProPlusGoldenTest`, `NudoHardTest`, diario on/off `DiaryNeutralityTest` compresi); nuovo `OperazioniCongiunteTest` 6 verdi.
  `spotlessApply` eseguito solo sui file toccati (le altre riformattazioni annullate).
- Prove locali (sandbox, partite brevi, non statistiche): Egitto seme 205/206 (obiettivo R2 con lo sbarco italiano in
  fattibilita': tappa 1 aerea tedesca, perdita 10 TUV, Italia prende e tiene l'Egitto 2 round); semi 201-203 con la versione
  senza la via anfibia: obiettivo R3 e **Hard Italia prende l'Egitto da sola al R1-R2** ⇒ operazione "superata" (da qui l'attesa
  e la fattibilita' via mare). Francia semi 204, 207, 209: completata al R6 (USA prendono Normandy da soli; UK rinforzo), al R8
  dopo 2 rinvii (sottomarini in 110 al R6, valore atteso negativo al R7), al R6 con lo sbarco UK delle mosse dell'operazione.
  **Contatore nudo: 0 differenze** su ~64.000 domande (2 partite complete con operazione, Asse e Alleati) fuori dalle risposte
  dell'operazione.

#### Autoplay in CI (run 42673273717, commit 428885d, tutto verde al 1° tentativo: test, release, 140 partite, nessuna fallita)
`[prova]`, 12 round, Equilibrato, semi 201-235, matrice mescolata, 4 configurazioni × 35. VC R12 del lato Pro+, media ± ds
[IC 95%]; differenze con IC di Welch.

| Configurazione | VC R12 del lato | Reddito finale | TUV perso | Contatore nudo (domande; risposte dell'operazione) |
|---|---|---|---|---|
| Asse nudo | 5,54 ± 1,17 [5,14, 5,95] | 60 | 894 | **0** (1.637.197; 0) |
| Asse nudo + Egitto | 5,17 ± 1,64 [4,61, 5,73] | 56 | 880 | **0** (1.673.795; 268) |
| Alleati nudo | 5,97 ± 1,65 [5,40, 6,54] | 110 | 1045 | **0** (2.260.982; 0) |
| Alleati nudo + Francia | 5,31 ± 1,57 [4,78, 5,85] | 103 | 1090 | **0** (2.205.059; 749) |

- **Effetto**: Egitto −0,37 VC [−1,05, +0,31], Francia −0,66 VC [−1,43, +0,11]: **non vale** per entrambe (nessun effetto
  positivo; per vedere differenze di questa grandezza servirebbero 95-231 semi). Contatore nudo **0** in tutte le 140 partite.
- **Egitto** (35 partite): round obiettivo R2 in tutte. Tappa 1 tedesca con attacco vero 19; tappa 1 "non necessaria"
  (Egitto senza difensori al R2) 13; bersaglio gia' dell'Asse senza tappa 1 (attesa/superata) 2; annullata senza tappa 1 1.
  Criterio 70%: 32/35 (91%) contando le tappe "non necessarie"; solo sugli attacchi veri 19/20 (95%) delle partite con
  difensori al round della tappa. Con attacco vero: Egitto preso nello stesso round 16/19. Tappa 2 approvata 31, attacco
  fatto 30. TUV perso medio: tappa 1 5,2, tappa 2 1,1. Preso 26/35, tenuto 1 round 26/26, 2 round 21/26.
  Egypt dell'Asse (nudo / nudo+Egitto): R3 40% / **80%**, R6 17% / 49%, R12 14% / 9%; prima presa 21/35 (R medio 3,2) /
  34/35 (R medio 3,1). L'operazione anticipa e allunga il possesso del Cairo ma il Regno Unito lo riprende entro R12, e le
  VC finali non migliorano. VC R12 dell'Asse con tappa 1 eseguita 5,00 ± 1,67 (19) contro 5,38 ± 1,63 senza (16): nessuna
  differenza utile (gruppi scelti dal gioco, non a caso).
- **Francia** (35 partite): round obiettivo R6 in tutte. Tappa 1 eseguita 32/35, completata 30, annullata 5, partite con
  rinvii 20 (33 rinvii; motivi: perdita attesa > tetto 11, nessuna unita' USA 6, valore atteso ≤ 0 6). Normandy presa 27/35
  (14 volte dagli USA da soli), tenuta 1 round 18/27, 2 round 12/27. Normandy alleata (nudo / nudo+Francia): R8 51% / 57%,
  R12 51% / 49%. Parigi riconquistata dagli Alleati: 12/35 partite (12 volte) / 9/35 (9 volte). TUV perso alleato +45
  [−11, +102].
- Giudizio: la meccanica funziona (operazioni avviate oltre il 90%, tappe tracciate, tappa 2 eseguita o rinviata secondo la
  condizione, contatore a 0), ma il coordinamento forzato **non vale** 1 VC: Egitto e Normandia sono presi prima o piu'
  spesso e poi persi, e il costo (aerei e truppe consumati, TUV perso Alleati in piu') annulla il guadagno.


### Step PROVA2 — variante v2 "presa e tenuta" delle operazioni congiunte (2026-11-09)

Dopo la prova di valore (si prende ma non si tiene) le due operazioni passano alla variante v2: lancio solo con valore d'alleanza
positivo contando il contrattacco atteso (unita' in portata + acquisti possibili alle fabbriche vicine), stato TENUTA con presidio
bloccato, rinforzi, riserve e copertura aerea, fine COMPLETATA dopo 2 round o FALLITA; Francia con Normandy testa di ponte e tappa
su Parigi. Correzione del bug "Hard britannico non vede lo sbarco" (causa nell'operazione: posizionamento nel round di un rinvio).
Vedi "Variante v2: presa e tenuta (step PROVA2)" e la modalita' `[prova2]`.
File: `ai/proplus/OperazioneCongiunta` (`Tenuta`, stati TENUTA/FALLITA, `bersaglio_finale`), `OperazioniCongiunte` (contrattacco,
`valoreAlleanza`, `minacciaPer`, tenuta, tappa finale con prefisso `finale_`, fix del posizionamento), `operazioni-congiunte.json`
(versione 2); autoplay `Monitor` (`territori_operazioni`), `ConfrontoTenuta` (nuovo), `ConfrontoProva` (chiama la sezione);
workflow `[prova2]` (semi 301-335). Nessun hook nuovo nelle classi Pro, Hard invariata.
- Test locali (JDK 25 da apt, Maven Central dietro mirror Google in `~/.gradle/init.d`, solo sandbox): `:game-core:test --tests
  'games.strategy.triplea.ai.*'` + `:proplus-autoplay:test` + `HeadedPlayerTypesTest`: **517 test, 0 falliti** (golden di Hard,
  `NudoHardTest`, `DiaryNeutralityTest` diario on/off, contatore nudo a 0 su un turno compresi). `OperazioniCongiunteTest` 11 verdi, 5
  nuovi: lancio con contrattacco (`valoreAlleanza` + contrattacco su Normandy con acquisti tedeschi), presidio bloccato, rinforzi verso il
  bersaglio + riserve negli acquisti, fine tenuta COMPLETATA/FALLITA, testa di ponte e tappa su Parigi.
- Prove locali (non statistiche, 12 o meno round): Egitto semi 201, 205, 206: lancio rinviato per contrattacco atteso (tenuta stimata
  0% al R2: 1 corazzato, 2-4 fanterie, artiglieria, caccia e bombardiere tattico britannici in portata contro un solo superstite di
  terra), 2 volte Egitto preso da Hard al R3 ⇒ TENUTA, rinforzi tedeschi aerei (tenuta 0% → 7%), perso al R4 (stime 0-7%, reale 0:
  coerente). Francia semi 204, 209: rinviata/annullata per contrattacco (14 fanterie + 8 artiglierie tedesche in portata + acquisti a
  Parigi) o perdita > tetto. Seme 207 (commit 65ebfd7) per la riproduzione del bug D.
- Correzioni durante le prove: presidio stimato vuoto (la "corsa media" del calcolatore tiene solo aerei) ⇒ almeno l'unita' di terra
  piu' forte; rinforzi mandati in un bersaglio perso (tenuta 0%) ⇒ nessun rinforzo se anche con tutte le unita' in portata la stima
  resta ≤ `soglia_ritirata`.

#### Autoplay in CI (run 42691097392, commit f6458c0, tutto verde al 1° tentativo: test, release, 140 partite, nessuna fallita)
`[prova2]`, 12 round, Equilibrato, semi 301-335 (nuovi), matrice mescolata, 4 configurazioni × 35. VC R12 del lato Pro+, media ± ds
[IC 95%]; differenze con IC di Welch; proporzioni con IC 95% normale.

| Configurazione | VC R12 del lato | Reddito finale | TUV perso del lato | Contatore nudo (domande; risposte dell'operazione) |
|---|---|---|---|---|
| Asse nudo | 5,69 ± 1,35 [5,22, 6,15] | 63 | 867 | **0** (1.617.799; 0) |
| Asse nudo + Egitto v2 | 5,46 ± 1,65 [4,89, 6,02] | 60 | 904 | **0** (1.686.102; 349) |
| Alleati nudo | 5,43 ± 1,80 [4,81, 6,05] | 104 | 1044 | **0** (2.319.955; 0) |
| Alleati nudo + Francia v2 | 5,29 ± 1,49 [4,78, 5,80] | 101 | 1068 | **0** (2.239.005; 896) |

- **Effetto in VC**: Egitto v2 −0,23 [−0,95, +0,49], Francia v2 −0,14 [−0,93, +0,65]: **non vale** per entrambe (servirebbero 682 e
  2101 semi per vedere differenze di questa grandezza). Contatore nudo **0** su 7,9 milioni di risposte.
- **Egitto**: Egypt dell'Asse (nudo / v2) R3 34% / 60%, R6 20% / 46%, R9 9% / 17%, **R12 9% / 9%** (Δ 0 punti [−13, +13]). Tappa 1
  eseguita solo 4/35; rinvii 52 (35 partite), 17 tappe 1 respinte esplicitamente per contrattacco atteso + 41 per valore d'alleanza ≤ 0;
  annullate 8. Tenuta iniziata 27/35, di cui **23 su Egitto gia' preso da Hard**; COMPLETATA 7, FALLITA 20 (tenuto in media 0,5 round).
  Presidio lasciato a Hard 12 volte. TUV perso Asse +37 [−23, +97] (aerei di copertura persi), Alleati −9.
- **Francia**: Normandy alleata (nudo / v2) R8 40% / 31%, R10 46% / 46%, **R12 46% / 43%** (Δ −3 [−26, +20]); Parigi R8 6% / 3%, R10
  9% / 17%, **R12 9% / 9%** (Δ 0 [−13, +13]). Tappa 1 su Normandy eseguita 8/35 (tutte con tappa 2), annullate 22 (contrattacco atteso 9,
  perdita > tetto 5, valore ≤ 0 5, round passato 3); tenuta iniziata 13 (5 senza operazione), testa di ponte tenuta 2 round 6/35, tappe su
  Parigi valutate 11 / tappa 1 eseguita **0** (perdita attesa > tetto 8 volte, il resto valore ≤ 0); Parigi presa 1 (senza operazione),
  tenuta fino a R12. Presidio lasciato a Hard 23 volte. TUV perso Alleati +24 [−43, +91].
- **Calibrazione** (la stima e' affidabile?): al lancio 12 stime (10 nella fascia 80-100%: stimata 94%, reale 80%; 2 a 40-59%: 56% /
  50%): poche ma ragionevoli. **Durante la tenuta la stima e' molto pessimista nelle fasce basse**: 0-19% → stimata 1%, reale **52%** (77
  stime); 20-39% → 27% / 64%; 40-59% → 48% / 100%; 60-79% → 73% / 100%; 80-100% → 94% / 97%.
- **Perche' non vale (dal diario e dai numeri)**: (1) il contrattacco e' **sovrastimato**: la stima somma TUTTE le unita' nemiche che
  possono raggiungere il bersaglio (il massimo di Hard, che non le manda mai tutte su un solo territorio) piu' meta' dei PU nemici in
  acquisti, quindi una tenuta stimata ~1% in realta' tiene la meta' delle volte; (2) di conseguenza i lanci sono quasi tutti bloccati
  (Egitto 4/35, Parigi 0/11) e la v2 lavora soprattutto su bersagli gia' presi da Hard; (3) la soglia di ritirata scatta su stime sbagliate
  (35 presidi lasciati a Hard, "rinforzi inutili") e quando i rinforzi partono costano unita' (Asse +37 TUV): il possesso intermedio
  migliora (Egitto R6 46% contro 20%) ma non arriva a R12. Non e' un problema di taratura delle soglie: la grandezza stimata (contrattacco
  massimo) non e' quella che decide l'esito (contrattacco che il nemico fa davvero).
- **Giudizio**: con la regola decisa prima della run ("se anche v2 non supera il rumore, la linea coordinamento si chiude") la linea delle
  operazioni congiunte scritte a mano **si chiude**: due varianti, 280 partite, nessun effetto distinguibile da 0 in VC, entrambi gli IC
  sotto +1. Le operazioni restano nel codice, spente di default.

### Step PROVALLM — operazioni v2 decise da un LLM nei punti di decisione (2026-11-09)

Dopo [prova] e [prova2] (nessun effetto in VC; causa misurata: la formula non prevede la risposta REALE del nemico) un LLM (Claude Sonnet
5.5) decide lancia/rinvia/procedi/tieni/ritira/annulla nei punti dove decideva la formula v2 di Egitto e Francia (tappe su Parigi
comprese), leggendo i numeri del motore; tutto il resto resta del motore. Vedi "Operazioni decise da LLM (step PROVALLM)" e la modalita'
`[provallm]`.
File: `ai/proplus/DecisoreOperazione`, `StoricoNemico`, `strategia/DecisioneOperazione`, `strategia/llm/PromptOperazione` (nuovi);
`OperazioniCongiunte` (punti di decisione, stato per l'LLM, storico, esito reale, `enemyPurchases` anche per fabbrica, `reinforceHold`
diviso in candidati + esecuzione senza cambiarne il comportamento); `DiaryRecorder.operationInput`; risorse `prompt-operazione-v1.md`,
`prezzi-stratega.json` (cache letta Sonnet 0,10); `proplus/strategia/contratto-v1.md` (schema v1.2); autoplay `--operazione-decisore`,
`--budget-operazioni`, `Monitor`/`Riepilogo` (uso e parametri), `ConfrontoProva` (etichetta LLM), `ConfrontoLlm` (nuovo); workflow
`[provallm]`. Nessun hook nuovo nelle classi Pro, Hard invariata; con l'interruttore spento nessuna chiamata e nessun calcolo in piu'.
- **Run [prova] 42673273717 "failure"**: nessun job fallito (143 riusciti, `powershell-tests` saltato, 140 partite verdi, release e
  autoplay validi). Manca il job `changes` (primo job di `proplus-release.yml`): non compare tra i job ne' tra i check ne' nel consumo ⇒
  errore lato GitHub nella creazione/avvio del job (nessun log disponibile dall'API; il messaggio e' solo nelle "Annotations" della
  pagina della run, bloccata dal proxy della sandbox). La run [prova2] 42691097392 ha `changes` verde ed e' "success".
- Test locali (JDK 25 da apt, mirror Google di Maven Central in `~/.gradle/init.d`, solo sandbox): `:game-core:test` 3127 (fallito solo
  `ContentDownloaderIntegrationTest`, rete della sandbox; `DiaryNeutralityTest` fallito 1 volta nella suite in parallelo sul controllo
  "replay senza diario", poi 2/2 verde da solo: instabilita' gia' nota, codice dell'operazione spento in quel test), `:ai:test` 13,
  `:game-headed:test` 93, `:proplus-autoplay:test` 23 verdi; golden Hard, golden Pro+, `NudoHardTest`, `OperazioniLlmTest` 6/6. Partita
  locale 4 round con LLM acceso e senza chiave: 4 decisioni registrate, tutte ripiego "LLM non disponibile", partita completata.

#### Autoplay in CI (run 42712911200, commit 36b9b28, tutto verde al 1° tentativo: test, release, 140 partite, nessuna fallita)
`[provallm]`, 12 round, Equilibrato, semi 401-435 (nuovi), matrice mescolata. VC R12 del lato Pro+, media ± ds [IC 95%].

| Configurazione | VC R12 del lato | Reddito finale | TUV perso del lato | Contatore nudo |
|---|---|---|---|---|
| Asse nudo | 5,17 ± 1,69 [4,59, 5,75] | 57 | 883 | **0** (1.649.313) |
| Asse nudo + Egitto decisa da LLM | 5,40 ± 1,88 [4,75, 6,05] | 60 | 871 | **0** (1.680.992; 280 dell'operazione) |
| Alleati nudo | 5,57 ± 1,65 [5,00, 6,14] | 108 | 1101 | **0** (2.305.064) |
| Alleati nudo + Francia decisa da LLM | 5,20 ± 1,41 [4,72, 5,68] | 102 | 1043 | **0** (2.207.438; 779) |

- **Effetto in VC**: Egitto LLM **+0,23 [−0,62, +1,08] "promettente"** (IC che arriva a +1, servirebbero ~960 semi per 0,23); Francia LLM
  **−0,37 [−1,10, +0,36] "non vale"**. Nessuno dei due "vale".
- **Decisioni** (239 chiamate, **0 ripieghi**, 0 errori, 0 risposte non valide): Egitto tappa 1 lancia 17 / rinvia 14 / annulla 13 (la
  formula avrebbe rinviato tutte e 44), tappa 2 procedi 16, tenuta tieni 58 / ritira 1 (formula ritira 18); Francia tappa 1 lancia 29 /
  rinvia 8 / annulla 4 (formula: rinvia 40 su 41), tappa 2 procedi 18 / rinvia 1 / annulla 2, tenuta tieni 47 / ritira 10 (formula ritira
  49). Diverse dalla formula: 70% delle tappe 1, 0-10% delle tappe 2, 29-68% delle tenute.
- **Calibrazione** (194 decisioni eseguite con esito; reale = bersaglio dell'alleanza al turno di chi chiude nel round dopo): errore medio
  per fascia **LLM 9,5 punti contro formula 48,2**, Brier 0,222 contro 0,449 ⇒ **l'LLM stima la tenuta meglio della formula: si'**. Per
  operazione: Egitto lancio stimato 0,56 / reale 0,76, tappa 2 0,83 / 0,81, tieni 0,73 / 0,76 (ben calibrato); **Francia lancio 0,67 /
  reale 0,31, tappa 2 0,62 / 0,22** (troppo ottimista), tieni 0,66 / 0,58. Nota: il prompt riportava le fasce misurate della formula in
  prova2 (fatto, non taratura): parte del vantaggio sulla formula viene da li'.
- **Costo**: $1,75 per tutta la run (tetto $40), $0,025 a partita (max $0,10), 3,4 chiamate a partita, 2,8 s per chiamata; token ingresso
  601K + cache letta 842K, uscita 44K. Il budget per partita ($0,57) non e' mai stato toccato.
- **Egitto**: Egypt dell'Asse (nudo / LLM) R3 34% / 74%, R6 17% / 51%, R9 3% / 26%, **R12 6% / 11%** (+6 punti [−7, +19]); preso 21/35,
  tenuta COMPLETATA 14/35, FALLITA 7. Decisioni giuste (calibrate, lanci con tenuta reale 76%), possesso molto piu' lungo, ma dopo la
  COMPLETATA le unita' tornano a Hard e il Regno Unito riprende il Cairo: l'effetto in VC a R12 resta piccolo. TUV perso Asse −13.
- **Francia**: Normandy alleata (nudo / LLM) R10 57% / 37%, **R12 51% / 40%** (−11 [−35, +12]); France R12 17% / 6%. Normandy presa 21/35 ma
  tenuta COMPLETATA **0/35**, FALLITA 20 (tenuta media 1,5 round), testa di ponte 2 round 3/35, tappe su Parigi valutate 4 / eseguite 0.
  **Perche' non vale**: (1) **stima dell'LLM sbagliata sul lancio** (0,67 contro 0,31): la Germania contrattacca Normandy davvero, a
  differenza di quanto suggerisce lo storico del nemico in altri territori; (2) l'esecuzione della tappa 2 (sbarco UK) lascia presidi che
  non reggono (procedi 18, tenuto 22%); (3) i lanci tolgono unita' all'offensiva normale di Hard (Normandy e Parigi meno alleate a R12 che
  in nudo). Le perdite in TUV non sono la causa: TUV perso Alleati −58 [−108, −9], Asse −83 [−141, −26] (scambi piu' pari).

### Step STRATEGA LLM — stratega LLM completo e giocabile (2026-11-10)

Voce giocatore "Pro+ Stratega LLM (Europe 1940)": Pro+ nudo (= Hard) + stratega LLM (Claude Sonnet 5.5, effort low) che sceglie a
inizio round il portafoglio di operazioni congiunte GENERALI (offensiva, sbarco, tenuta, rinforzo all'alleato) dai candidati calcolati
dal motore, e decide procedi/rinvia/tieni/ritira nei punti di decisione; il motore le esegue con la meccanica v2 generalizzata
(definizioni dinamiche); senza chiave/errore/tetto gioca come Hard con un avviso. Vedi "Stratega LLM completo (step STRATEGA LLM)"
e la modalita' `[smoke]`.
File: nuovi `ai/proplus/ProPlusStrategaAi`, `Stratega`, `StrategaCandidati`, `StrategaConfig`, `StrategaDecisione`, `StrategaDiario`,
`StrategaFuoriLista`, `StrategaSimulato`, `strategia/llm/PromptStrategaV4`, `PromptOrdiniTurnoV3`, risorse `stratega-llm.json`,
`prompt-stratega-v4.md`, `prompt-ordini-turno-v3.md`; modificati `OperazioneCongiunta` (operazioni dinamiche, `tutte`),
`OperazioniCongiunte` (punti d'ingresso su tutte le operazioni, `valutaTenuta`, paracadute Hard per le dinamiche, `germanPresence`
solo per le scritte a mano), `DecisoreOperazione` (prompt v3 per le dinamiche, tetto $ comune ai due livelli, uso per chiave,
trasporto simulato), `ProPlusAi` (operazioni in sequenza), `ProPlusTuning` (rinforzi dello stratega come ammassamento),
`DiaryRecorder.stratega`, `ProfiloStratega` (tetto $), `HeadedPlayerTypes` (+ test), `StrategistPanel` (campo "Tetto Stratega LLM");
autoplay `--tipo stratega`, `Monitor`/`Riepilogo` (`stratega_llm`), `ConfrontoSmoke` (nuovo), `RiepilogoGenerale`; workflow `[smoke]`;
zip con `LEGGIMI-TEST.txt` (+ sezione in `LEGGIMI.txt`); `contratto-v1.md` (schema 1.3). `avvia.bat` e `aggiorna.ps1` NON toccati.
Nessun hook nuovo nelle classi Pro: Hard invariata.
- Test locali (JDK 25 da apt, mirror Google di Maven Central in `~/.gradle/init.d`, solo sandbox): `:game-core:test --tests
  'games.strategy.triplea.ai.*'` + `:ai:test` + `:game-headed:test` + `:proplus-autoplay:test`: **638 test, 0 falliti** (golden Hard
  `HardPriorityGoldenTest`/`HardNeutralityGoldenTest`, `ProPlusGoldenTest`, `NudoHardTest`, `DiaryNeutralityTest` diario on/off,
  `OperazioniCongiunteTest`, `OperazioniLlmTest` compresi). Nuovi: `StrategaLlmCompletoTest` 13 (registrazione nudo + LLM + tetto dal
  profilo; nessuna chiave = nessuna operazione e un solo avviso; errore / risposta non valida / tetto $ = nessuna chiamata o nessuna
  operazione; ripiego dei punti di decisione = Hard; candidati <= 8 con numeri e definizioni valide; portafoglio entro max 3 con
  rifiuti motivati, fuori lista rifiutata, candidato/operazione sconosciuti; schema strict; tenuta: presidio bloccato, rinforzi,
  riserve, COMPLETATA; rinforzo: unita' di un'altra nazione, FALLITA se perso; offensiva: riserve <= 30%, raduno trattenuto, tappa 1
  valutata, annullata = unita' a Hard; sbarco: zona, raduno, trasporti nelle riserve, bersaglio successivo; nessuna operazione ne'
  chiamata per gli altri giocatori), `HeadedPlayerTypesTest` (voce elencata dopo "Pro+ (AI)" e istanziabile).
- Prove locali (non statistiche): partita 4 round Asse Stratega simulato (offensive France/Egypt, tenuta Germany: Egypt preso dall'Italia
  con tappa 2 approvata, poi FALLITA; France e Germany COMPLETATE; rifiuti "gia' 3 operazioni attive"); partita 2 round Alleati senza
  chiave (nessuna chiamata, nessun candidato calcolato, "nessuna decisione ... LLM non disponibile", gioca come Hard).
  Correzioni dalle prove: tenuta proposta su minacce di soli aerei (ora servono nemici di terra); offensiva aerea senza raccolta aerei
  (ora `aerei_apre` + raccolta entro 2).

#### Autoplay in CI (run 42775993327, commit 805c684, tutto verde al 1° tentativo: test, release `proplus-latest`, 12 partite [smoke])
`[smoke]`, 12 round, Equilibrato, semi 501-506, Stratega LLM (Sonnet 5.5 vero, secret) contro Hard. **Non e' una misura di forza.**
- **12/12 partite completate**, nessun errore nei log, nessun ripiego (paracadute mai usato), 11-12 round decisi dall'LLM su 12 per
  partita; durata 5-8 min per partita.
- **Costo**: 207 chiamate (17,3 a partita), **$2,84 la run** (tetto 30), **$0,237 a partita** (max $0,31; tetto per partita 2).
- **Operazioni** (93 avviate): offensiva 49 (eseguite 13, completate 7, fallite 3, annullate 30, in corso 9), rinforzo 36 (eseguite
  36, completate 8, fallite 3, annullate 21), tenuta 5 (completate 2, annullate 2), sbarco 3 (eseguito 1, annullate 3): **4 tipi usati
  realmente**. Rifiutate dal motore 3 (bersaglio gia' in un'operazione 2, massimo 3 attive 1). Azioni strategiche: avvia 93, continua
  77, annulla 51, modifica 2; ordini: tenuta tieni 25 / ritira 28, tappa1 lancia 4 / rinvia 1 / annulla 4, tappa2 procedi 1.
  Lo stratega annulla molto (spesso "bersaglio gia' nostro" o "trattiene unita' che servono altrove") e molte offensive non arrivano alla
  tappa 1.
- **Calibrazione** (la tabella della sezione [smoke] contava anche le stime di annulla/rinvia/ritira, che hanno prob ~0 e falsano le fasce
  basse: corretto nello step ANALISI ANNULLAMENTI, `ConfrontoSmoke.NON_ESEGUITE`). Ricalcolata a mano sulle sole azioni eseguite:
  livello strategico (avvia/continua/modifica, 124 stime, esito a fine durata) errore medio **18,7 punti**, troppo pessimista (0-19% →
  reale 57%, 20-39% → 73%, 60-79% → 80%, 80-100% 88% → 95%); per tipo offensiva 0,54 / reale 0,63, rinforzo 0,62 / 0,93, tenuta 0,47 /
  0,60, sbarco 0,26 / 0,60 (n 5); ordini del turno (lancia/procedi/tieni, 24 stime) errore **15,6 punti**.
- VC R12 del lato Stratega (solo informative, 6 semi, nessun riferimento Hard vs Hard nella run): Asse 3, 6, 5, 5, 6, 7 (media 5,3);
  Alleati 5, 5, 8, 4, 6, 4 (media 5,3).

### Step ANALISI ANNULLAMENTI — perche' lo Stratega LLM annulla (run [smoke] 42775993327) (2026-11-10)

Solo analisi dei diari della run [smoke] (zip `autoplay-latest`, commit 805c684): nessuna partita nuova, nessuna modifica al
comportamento. Documento completo con la tabella delle 56 operazioni: `proplus/analisi/annullamenti-smoke-42775993327.md`.
- **Conteggi**: 93 avviate, **56 annullate** (52 dal livello strategico, 4 dagli ordini; il "51" del riepilogo erano le azioni `annulla`
  nei record). L'LLM vede sempre le operazioni in corso e il loro stato (55/56): non e' una causa. Limite di 3 operazioni: irrilevante (1 rifiuto).
- **Cause**: C1 bersaglio preso da Hard/alleato prima delle tappe 15 (France R1 in 6 partite su 6: 3 annullate, 3 "completate" senza
  operazione); C2 rinforzo con `tenuta_50_con_rinforzi_pct` della stima rapida di `StrategaCandidati.tenuta()` (nemici dal piu' caro al
  50%, rinforzi = tutte le unita' in portata, aaGun compresi) a 100% contro `valutaTenuta` 0-29% al punto di decisione con gli stessi
  input: ritirati nel round di avvio, annullati il round dopo, 18; C3 presa del candidato con tutte le unita' in portata, tappa con solo
  gli aerei riservati (win 0 o perdita > tetto; Mosca lanciata 5 volte, mai eseguita) 7; C4 raccolta/flotta non realizzata 4; C5 candidato
  uscito dagli 8 2; C6 ripensamento sugli stessi numeri (avviate con tenuta 0 a ogni impegno; il punto 4 del prompt v4 "motore troppo
  pessimista" spinge a lanciare contro i numeri: 32/52 offensive/sbarchi con tenuta al 50% <= 5%) 3; G giustificati 7.
  **Artefatti 46 (82%), LLM 3 (5%), giustificati 7 (12,5%)**; nel merito l'annullamento e' giusto in 53/56: niente inerzia sugli
  annullamenti, il problema e' il lancio. Oscillazione in senso stretto (stesso bersaglio riavviato entro 2-3 round): 6 (11%). 6
  "annullate" erano gia' perse (FALLITE non registrate perche' la chiamata strategica precede l'aggiornamento del motore).
- **Offensive non eseguite 36/49**: C1 13, C3 7, C4 2, C5 2, C6 3, G 2, avviate al R12 5, bloccate fino a fine partita 2. Le 13
  "eseguite" del riepilogo sono 10 prese di Hard senza operazione + **3 tappe vere**. Ordine di turno mai causa.
- **Costo**: 470 PU di acquisti obbligati per operazioni poi annullate (65% delle riserve, 3,5% dei PU spesi; unita' non perse, mix e
  luogo non di Hard); 78 unita' (~795 TUV, quasi tutte aeree) spostate verso raduni abbandonati; nessuna perdita in combattimento.
- **Correzioni proposte (non implementate)**, annullamenti evitati: (1) una sola stima di tenuta nei candidati rinforzo/tenuta con i
  rinforzi realmente movibili 18; (2) escludere i bersagli che Hard attacca nel round / passare in TENUTA senza chiedere 15; (3) presa
  del candidato con le forze che l'operazione impegnera' 7; (4) aggiornare lo stato delle operazioni prima della chiamata strategica
  (contabilita': 6 annullate -> FALLITE); (5) fattibilita' come filtro 4; (6) prompt senza la spinta contro i numeri del motore 3;
  (7) candidati persistenti per le operazioni in corso 2; (8) isteresi sul RI-avvio (rete di sicurezza). 1+2+3 = 40/56, 1-7 = 49/56.
- **Anomalie** (non corrette): Alleati seme 503 R7 chiamata strategica fatta (annullamento applicato) ma record del diario e portafoglio
  del round persi: eccezione in `Stratega.Round.applica` dopo l'annullamento, solo in `ProLogger.warn`; la colonna "Eseguite" di
  `ConfrontoSmoke` conta le prese di Hard senza operazione e i rinforzi ritirati.
- **Unica modifica di codice**: `ConfrontoSmoke` esclude dalla calibrazione le azioni annulla/rinvia/ritira (`NON_ESEGUITE`, `eseguita`),
  + test `AutoplayTest.smokeCalibrationLeavesOutCancelPostponeAndWithdraw`. Verificato rigenerando il riepilogo dalle 12 partite della
  run: strategico 18,7 punti su 124 stime (prima 30,1 su 162), ordini 15,6 su 24 (prima 34,3 su 51) = ricalcolo a mano.
- Test locali (JDK 25 da apt; Maven Central 429 ⇒ init script in `~/.gradle/init.d` con il mirror Google SOLO in
  `dependencyResolutionManagement` (addFirst, dopo le impostazioni) e `pluginManagement` (beforeSettings): un blocco `allprojects
  { repositories }` rompe la build, `FAIL_ON_PROJECT_REPOS`): `:proplus-autoplay:test` 24/24, `spotlessCheck`, `pmdMain`, `pmdTest`,
  `:game-headed:compileJava` verdi. Attenzione: `:proplus-autoplay:spotlessApply` riformatta 4 file non toccati (ConfrontoConferma,
  ConfrontoHard, ConfrontoVarianza, TestQualita): ripristinati, non committare quelle differenze.
- Push senza `[smoke]`/`[autoplay]`: solo build e release `proplus-latest`, nessuna partita in CI.


### Step COERENZA STIME — una sola stima per candidati, punti di decisione ed esecuzione (2026-11-10)

Dall'analisi degli annullamenti (684652e): 46/56 annullamenti erano artefatti di numeri incoerenti del motore. Questo step rende i
numeri coerenti (una sola stima), senza inerzia sugli annullamenti e senza budget difensivo. Vedi "Coerenza delle stime (step
COERENZA STIME)" e lo schema 1.4 in `proplus/strategia/contratto-v1.md`.
File: nuovi `ai/proplus/StimaUnica`, `CauseAnnullamento`, risorse `prompt-stratega-v5.md`, `prompt-ordini-turno-v4.md`
(`PromptStrategaV4`→`PromptStrategaV5`, `PromptOrdiniTurnoV3`→`PromptOrdiniTurnoV4`, contratto 1.4), test `CoerenzaStimeTest`;
modificati `OperazioniCongiunte` (solo per le operazioni dello Stratega: `step1Stratega`, presa di Hard, stato prima della
decisione, fattibilita', sicurezza realistica, tenuta realistica, unita' trattenute, cause, tetto nel diario), `StrategaCandidati`
(screening rapido + stima unica sui primi 14, scarti motivati, tetto proporzionale), `Stratega` (aggiornamento prima della
decisione, `stima_motore_ora`/`al_lancio`, riavvio, cause, blocchi, `applica` robusto), `StrategaConfig` + `stratega-llm.json`
(valori nuovi documentati nella `nota_coerenza`, NON tarati), `StrategaDiario` (`scriviMinimo`, chiavi nuove nel riepilogo),
`DiaryRecorder.purchaseDefenseShare` (conteggio quota PU), `ProPlusAi.purchase` + `ProPlusTuning.holdCombatForPurchase`
(solo nazioni dello Stratega), `DecisoreOperazione` (prompt v4), autoplay `ConfrontoSmoke` (+ test), workflow `[smoke]` semi
601-606. `avvia.bat` e `aggiorna.ps1` NON toccati. Hard, Hard Beta, Pro+ (AI) e le operazioni scritte a mano invariati (ogni
cambiamento e' dietro `OperazioneCongiunta.isStratega` o `Stratega.gioca`).
- Test locali (JDK 25 da apt, mirror Google di Maven Central in `~/.gradle/init.d` con repository dal nome univoco e controllo
  `findByName`, altrimenti "repository with name ... already exists"): `:game-core:test --tests 'games.strategy.triplea.ai.*'`
  516, `:ai:test` 13, `:game-headed:test` 94, `:proplus-autoplay:test` 25: **0 falliti** (golden Hard `HardPriorityGoldenTest`
  1 + `HardNeutralityGoldenTest` 2, `NudoHardTest` 2, `DiaryNeutralityTest` 3 diario on/off, `ProPlusGoldenTest`,
  `OperazioniCongiunteTest` 11, `OperazioniLlmTest` 6, `StrategaLlmCompletoTest` 13 aggiornato). Nuovi `CoerenzaStimeTest` 8:
  stessa stima al candidato e al punto di decisione (stesso stato, dadi con lo stesso seme), bersaglio preso da Hard → TENUTA
  senza LLM / chiuso senza LLM (C1), FALLITA prima della chiamata strategica, candidato infattibile scartato (zona non sicura) e
  mai tra i candidati, tetto proporzionale e richiesta dell'LLM entro il massimo, nessun riavvio entro 3 round senza +5 punti,
  record del round scritto anche con un errore in `applica`; `AutoplayTest.smokeCountsOnlyTheEngineStepsAsExecutedAnd...`.
  PMD/spotless: le violazioni restano solo in file preesistenti non toccati (stesse di prima: `OperazioniAnfibie` 839,
  `OperazioniCongiunte.ordiniTenuta`/`gatherPlanes`, `Direttive`; formattazione di `ProPlusAi`, `StrategaSimulato`, ...):
  `spotlessApply` NON va lanciato sull'intero modulo (riformatta file non toccati).
- Prove locali con lo Stratega simulato (`-Dproplus.stratega.simulato=true`, 3-7 round, semi 601-604, nessun errore, 25-30 s a
  round): hanno trovato e fatto correggere due incoerenze vere: (1) per un round futuro la stima contava unita' "raggiungibili
  ora" che l'operazione non trattiene (Syria 100% → 11% alla tappa): ora solo cio' che l'operazione trattiene; (2) Hard pianifica
  gli attacchi all'acquisto: i rinforzi trattenuti solo al combattimento erano gia' stati usati (2 caccia russi del rinforzo di
  Egypt sui Paesi Baltici): ora trattenuti dall'acquisto.

#### Autoplay in CI (run 42803941666, commit 1f1c7e2, tutto verde: test, release `proplus-latest`, 12 partite [smoke] semi 601-606)
**Run NON valida come misura**: credito API Anthropic esaurito durante la run. 104 chiamate strategiche su 128 e 6 degli ordini
sono fallite con "Your credit balance is too low" (il messaggio dice "su Haiku", ma e' solo un'etichetta fissa del client; il
modello era Sonnet). 6 partite su 12 (semi 604-606) senza nessun round deciso dall'LLM; nelle altre 6, 5-8 round decisi su 12.
- **12/12 partite completate** (paracadute = Hard funzionante), 164 chiamate, **costo $0,630** (fino all'esaurimento del credito).
- Operazioni avviate 13, tutte TENUTA (completate 6, fallite 5, annullate 1 "giustificato", in corso 1), eseguite dal motore
  11/13. **Nessuna offensiva ne' sbarco avviato**: nei 24 round decisi l'LLM ha rifiutato le offensive perche' 178 candidati
  offensivi su 182 avevano successo 0% (tappa 2 senza attaccanti in 166). Causa: difetto di 1f1c7e2. Per i round futuri la stima
  contava solo le unita' gia' in raccolta, e la fattibilita' impone sempre il round obiettivo >= round + 1, quindi ogni conquista
  aveva k >= 2 e forze nulle. L'LLM ha seguito correttamente i numeri del motore.
- Criteri: artefatti C1-C5 0/13 (0%); offensive/sbarchi eseguiti dal motore 0/0 (non misurabile); mediana |stima candidato -
  stima al punto di decisione| **0 punti** su 12 operazioni (solo tenute); calibrazione tenuta: LLM 37,5 punti (21 stime,
  80-100% → reale 63%), stima del motore al lancio 48,1 punti (12 stime, 100% → 55%), ordini 5,5 punti (13 stime). Candidati
  scartati 1.325 (in prevalenza "Hard lo prende da solo" e raccolta oltre l'orizzonte). Su sole tenute e su meta' delle partite
  questi numeri NON dicono se lo step funziona.
- **Correzione** (commit successivo, solo prove locali con lo Stratega simulato, semi 604-605, 7 round): forze per i round futuri =
  raggiungibili entro k round + sbarcabili + gia' in raccolta, con `avvicina` e `trattenute` che le portano e le tengono; le
  offensive tornano con presa 94-100%, ma la tenuta stimata contro il contrattacco realistico resta bassa (5-27%): successo >= 20%
  in 4 candidati offensivi su 34. Coerenza locale mista: Syria 26 → 27, Egypt 6 → 0, Morocco 7 → 0; rinforzi Denmark 99 → 1,
  France 100 → 16 (stato cambiato tra lancio e decisione).
- **Da rifare**: [smoke] con credito API ricaricato (stessi semi 601-606).
- **Diagnostica per la nuova [smoke]** (solo diario, NON nello stato inviato all'LLM, nessun cambio di comportamento):
  `stratega-analisi-R<N>-<alleanza>.json` (per ogni conquista valutata: presa, tenuta, impegno nemico e se era il minimo
  prudente, TUV nemico distrutto atteso = difensori + rinforzi tra le tappe - residui dopo la tappa 2, TUV perso atteso nelle
  tappe, presidio perso atteso, scambio TUV, esito del motore "in lista"/"scartato: motivo"; `StimaUnica.Stima.jsonAnalisi`,
  `StrategaCandidati.analisi`); nel registro di ogni operazione `trattenute_acquisto` [{round, nazione, stato, round_obiettivo,
  unita, tuv, ids}] (unita' tenute fuori dagli attacchi di Hard all'acquisto), copiato in `stratega-riepilogo.json`.

#### Autoplay in CI (run 42822465005, commit eb20be2 = 2d7e78c + diagnostica, tutto verde, 12 partite [smoke] semi 601-606)
Run valida: 12/12 completate, 143/144 round decisi dall'LLM (1 risposta non valida), 209 chiamate, **$2,59** (tetto 30), $0,22 a
partita. Operazioni 56: tenuta 45 (eseguite dal motore 40, completate 21, fallite 12, annullate 3), offensiva 10 (eseguite 1, prese
da Hard 1, fallite 2, annullate 8), sbarco 1 (in corso). Rifiutato 1 riavvio (Holland Belgium).
- **Criteri**: artefatti C1-C5 **7/56 (13%) > 10%: NO**; offensive/sbarchi eseguiti dal motore **1/11 (9%) < 30%: NO**; mediana
  candidato/primo punto di decisione 0 punti su 43, MA quasi solo tenute: per le offensive la stima del round dopo il lancio
  differisce di **77 punti** di mediana (11 casi: Syria 80-89% → 0-27% in 4 partite, Caucasus 100 → 3, Southern France 100 → 0):
  **NO per le offensive**. Calibrazione: stima del motore al lancio offensive 91% → reale 29% (7), tenute 99% → 71% (35); LLM
  strategico 34,1 punti (offensive 70,2), ordini 6,8.
- **Causa principale** (dalle stime del round dopo): le unita' contate per una conquista futura NON sono trattenute. `trattenute`
  in preparazione tiene solo le unita' di TERRA contate e `gathered` solo cio' che e' ai luoghi di raccolta: gli aerei contati
  (Syria: 5 caccia + 5 tattici al lancio, 1-2 al round dopo) li usa Hard nel suo turno. Le 7 "C5" sono questo caso (candidato poi
  scartato perche' Hard lo prende da sola o raccolta aerea non sicura): la regola di `CauseAnnullamento` mette C5 prima del
  controllo del calo di stima, quindi la classe giusta sarebbe C3.
- **Diagnostica** (`stratega-analisi-R*.json`, 196 conquiste in lista + 21 scartate dopo la stima): impegno nemico = minimo
  prudente 0,5 in 63/196; tenuta < 20% in 158 dei 185 non avviati; scambio TUV atteso delle tappe > 0 in 57 non avviati (43 con
  tenuta < 20%). Valore d'alleanza (presa x valore x tenuta - perdite) > 0 solo in 7 non avviati; contando i TUV nemici distrutti
  attesi diventa > 0 in altri 42; con tenuta 100% in altri 23. Unita' trattenute all'acquisto: 134 registrazioni (1.726 unita',
  113 per tenute); per tappe poi rinviate 3 (28 unita', 1 turno ciascuna). Un solo calo >= 30 punti a un punto di decisione
  (Syria seme 602: tappa 1 "2 bomber, 5 fighter, 5 tactical" → "2 bomber, 2 fighter, 2 tactical", presidio "2 art, 2 inf" → "1
  inf"); nessun caso tipo Denmark tra le tenute.

### Step C1-bis — aerei trattenuti, ordine delle cause, valore d'alleanza in PU (2026-11-10)

Vedi "Step C1-bis" (sezione "Coerenza delle stime"). File: `StimaUnica` (aerei contati solo se trattenibili, `valoreAlleanza`/
`jsonValore`), `OperazioniCongiunte` (`trattenute` con ogni unita', `avvicina`, `colpisceDaQui`, `gatherPlanes` sugli aerei
contati, trattenute nel combattimento di preparazione, tappa 1 con il valore in PU), `CauseAnnullamento` (ordine),
`StrategaCandidati` (`valoreBersaglioPu`, `indice_valore`), `StrategaConfig` + `stratega-llm.json` (`valore_pu`), `Stratega`
(`stima_round_dopo`), `StrategaDiario`, prompt v5 (1 riga), `contratto-v1.md`, `ConfrontoSmoke`, workflow (semi 701-706).
Hard, Pro+ (AI) e operazioni scritte a mano invariati.
- Test locali: `:game-core:test --tests 'games.strategy.triplea.ai.*'` + `:proplus-autoplay:test` + `:ai:test` **557, 0
  falliti** (golden Hard, `NudoHardTest`, `DiaryNeutralityTest` diario on/off compresi); `CoerenzaStimeTest` 11 (nuovi: aereo che
  colpisce da dove e' contato e trattenuto all'acquisto, aereo che dovrebbe prima avvicinarsi non contato; valore in PU con
  componenti e formula; calo di stima C3 prima di C5); `:game-headed:compileJava` verde.
- Cause della run 42822465005 ricalcolate con il nuovo ordine (stima ora = `stima_motore_ora` nello stato della chiamata che
  annulla): 11 annullate = **C3 6, giustificato 5** (prima C5 7, giustificato 4): le 7 "C5" erano 6 Syria/Southern France/
  Caucasus con successo 80-100% → 0-27% e West India con contrattacco massimo 3 → 16 TUV. Artefatti C1-C5 6/56 (11%).

#### Autoplay in CI (run 42833255633, commit 21f57be, tutto verde, 12 partite [smoke] semi 701-706)
12/12 completate, 144/144 round decisi dall'LLM, 0 ripieghi, 222 chiamate, **$3,08** (tetto 30), $0,26 a partita. Operazioni
69: tenuta 48 (eseguite dal motore 46, completate 28, fallite 11, annullate 2), offensiva 18 (eseguite 4, completata 1, fallita 1,
annullate 13), sbarco 3 (preso da Hard 1, annullato 1). Aerei trattenuti: 130 turni-aereo in 21 operazioni.
- **Criteri**: artefatti C1-C5 **11/69 (16%) > 10%: NO** (C3 9, C2 1, C5 1; giustificati 5); offensive/sbarchi eseguiti dal
  motore **4/21 (19%) < 30%: NO**; mediana candidato → primo punto di decisione 0 punti su 50 (quasi tutte tenute); **lancio →
  round dopo per le offensive mediana 26 punti su 19 (criterio <= 15): NO** (era 77). Calibrazione del motore al lancio: offensive
  92% → reale 15% (13), tenute 99% → 79% (38); LLM strategico 33,7 punti (offensive 68,4), ordini 4,9. VC R12 (informative):
  Asse Stratega 5,2 / Hard 5,8; Alleati Stratega 4,8 / Hard 6,2.
- **Perche' (dai diari)**: (1) Syria R1 lanciata in 6 partite su 6 e annullata al R2 in 6 su 6 (C3): i 3 TUV di difensori
  francesi spariscono prima della tappa (Hard italiana la prende o la svuota: l'LLM lo dice in tutte e 6 le motivazioni), la
  tappa 1 di soli aerei passa a win 0% perche' senza difensori la formula da' 0 a una tappa senza terra (artefatto del numero,
  non delle forze), e la tenuta stimata oscilla 81-91% → 21-100% con +7 TUV di contrattacco contato e 1 fanteria in meno nel
  presidio (stima di tenuta molto sensibile su stack piccoli). Il valore d'alleanza di Syria era 38 PU di cui 49 TUV nemici
  distrutti attesi (46 di rinforzi britannici tra le tappe) contro 4 PU di bersaglio: i TUV distrutti hanno reso il lancio piu'
  attraente. (2) Offensive tardive (Greece R10 x2, Iraq R11): la tappa 2 conta unita' di terra raggiungibili entro k x movimento
  (es. 9 artiglierie italiane, carri tedeschi da Bryansk), ma la "sicurezza raduni" nega i passi (15-34 mosse negate per turno)
  ⇒ le unita' restano ferme (ora trattenute) e il round dopo non sono piu' entro (k-1) x movimento ⇒ la tappa 2 crolla (9 art.
  5 fant. → 1 carro, win 100 → 0). Gli aerei ora restano (5-9 turni-aereo per operazione); il calo e' sulle unita' di terra che
  il motore conta ma non puo' muovere. (3) Tenute: buone (46/48 eseguite, calibrazione 99 → 79).
- Non tarato (regola dello step). Correzione coerente con lo step (da decidere): contare per un round futuro solo le unita' di
  terra che hanno un percorso SICURO verso la raccolta (la stessa prova di `stepToward`/`sicuro` usata per muoverle), e per una
  tappa senza difensori nemici non usare il win% della tappa 1 nel confronto (presa gia' 100%).

### Step C1-ter — raggiungibilita' = movimento, bersaglio vuoto, TUV distrutti (2026-11-10)

Vedi "Step C1-ter". File: `OperazioniCongiunte` (`passiSicuri`, `arriviSicuri`, `haPercorsoSicuro`, `luoghiRaccolta`,
`routeFor` con portata, `stepToward`/`gatherPlanes` sullo stesso controllo, testo della tappa 1), `StimaUnica` (forze con
esclusioni, bersaglio vuoto, `destroyed`, campi `bersaglioVuoto`/`soloAerei`/`esclusePercorso`), `stratega-llm.json` (nota),
prompt v5 (2 righe), `ConfrontoSmoke`, workflow (semi 801-806), `CoerenzaStimeTest` +3. Hard, Pro+ (AI), operazioni scritte a
mano invariati (tutto dietro le operazioni dello Stratega).
- Test locali: `:game-core:test --tests 'games.strategy.triplea.ai.*'` + `:proplus-autoplay:test` + `:ai:test` **560, 0 falliti**
  (golden Hard, `NudoHardTest`, `DiaryNeutralityTest` compresi); nuovi: fanteria con l'unico passo negato dal controllo di
  sicurezza non contata (contata se il passo e' sicuro); bersaglio vuoto con soli aerei presa 0 e nota, con un carro presa 100%,
  senza win% della tappa 1; TUV distrutti <= difensori presenti con rinforzi nemici attesi > 0. Partita locale 3 round con lo
  Stratega simulato: 89 s (nessun rallentamento).

#### Autoplay in CI (run 42848125217, commit 291b47c, tutto verde, 12 partite [smoke] semi 801-806)
12/12 completate, 143/144 round decisi (1 risposta non valida), 195 chiamate, **$2,68** (tetto 30), $0,22 a partita. Operazioni
44: tenuta 38 (eseguite dal motore 36, completate 18, fallite 13, in corso 7), offensiva 4 (prese da Hard 2 = completate senza
tappe, annullate 2), sbarco 1 (eseguito, fallito), rinforzo 1.
- **Criteri**: artefatti C1-C5 **1/44 (2%) <= 10%: SI'** (C3 1; giustificato 1); offensive/sbarchi eseguiti dal motore **1/5 (20%)
  < 30%: NO**; lancio → round dopo per le offensive mediana **18 punti su 5 (<= 15): NO** (era 26, prima 77); calibrazione del
  motore al lancio: offensive 99% → reale 75% (4; era 92 → 15), sbarco 100 → 0 (1), tenute 99 → 62 (29). LLM strategico 37,9 punti
  (offensive 12,1), ordini 6,2. Escluse per percorso non sicuro: 1 caccia in 1 operazione; lanci con presa 0 "solo aerei": 0;
  turni-aereo fermi 39 in 5 operazioni. VC R12 (informative): Asse Stratega 5,2 / Hard 5,8; Alleati Stratega 5,0 / Hard 6,0.
- **Perche' (dai diari)**: le offensive lanciate sono crollate da 18 a 4 (+1 sbarco): con i TUV distrutti dei soli difensori il
  valore d'alleanza dei bersagli poveri e' negativo (Syria non e' piu' lanciata in nessuna partita). Delle 5 conquiste: Algeria
  (R2) e Normandy (R8, offensiva) prese da Hard prima delle tappe (TENUTA, completate, non contano come eseguite dal motore: e'
  questo che tiene il criterio al 20% su un campione di 5); Libya annullata "giustificato" (rinforzi nemici tra le tappe 3 → 169
  TUV, contrattacco 3 → 48); Iraq annullata C3 (successo 100 → 25: il presidio stimato passa da 3 carri + 1 mech a 1 carro perche'
  la tappa 1 scende da 23 a 16 carri e la tappa 2 da 3 a 2); sbarco su Normandy eseguito dal motore e perso al R9
  (contrattacco 16 → 30). Le differenze lancio → round dopo: Libya 97, Iraq 75, sbarco 18, Algeria 0, Normandy 0 (mediana 18).
- Non tarato. Restano: (a) Iraq: 7 carri e 3 mech contati al lancio non ci sono piu' nella stima del round dopo, anche se le
  unita' contate sono trattenute (acquisto, combattimento, non combattimento): causa NON verificata (candidati: perse in difesa
  nel turno nemico, prese da un'altra operazione dell'alleanza, guardia della capitale); (b) campione piccolo (5 conquiste):
  servono piu' partite per giudicare il 30%.

### Step C2 — budget difensivo calcolato (2026-11-10)

Vedi "Budget difensivo calcolato (step C2)". File: nuovi `ai/proplus/Difesa`, `Tracciamento`, `ai/pro/ProDefensePlan`, test
`DifesaTest` (7), `DefensePlanPurchaseTest` (2); modificati `ProTuning` (+`defensePlan`, default vuoto), `ProPurchaseAi` (piano
al posto di `defend_land`, ordini limitati a PU_strategia), `ProPlusTuning` (`setDefensePlan`), `ProPlusAi` (calcolo all'acquisto,
`playDefense`), `StimaUnica` (`nemiciReali`, `soloNemiciReali`, `contate`, `tenuta` condivisa), `OperazioniCongiunte.minaccia`
(nemici reali per lo Stratega), `Stratega` (liste, stato `difesa_calcolata`, tracciamento, vincoli, `setTettoStrategia`),
`StrategaDecisione`/`PromptStrategaV5` (contratto 1.5), `StrategaConfig`/`stratega-llm.json` (`tetto_strategia_pct` 70 al posto di
`quota_pu_max_pct` 30, blocco `difesa`), `StrategaDiario`, `StrategaSimulato`, prompt v5, `contratto-v1.md`; autoplay
`--tetto-strategia`, `ConfrontoSmoke.difesa`, workflow semi 901-906. Test locali: AI di game-core + autoplay + `:ai` + game-headed
verdi (golden Hard, `NudoHardTest`, `DiaryNeutralityTest` compresi).

#### Autoplay in CI (run 42868691448, commit 52b7463, tutto verde, 12 partite [smoke] semi 901-906)
12/12 completate, 0 ripieghi, 177 chiamate, **$2,86**. **Risultato fortemente negativo per l'Asse**: VC R12 Asse Stratega **0,33**
(1, 0, 0, 1, 0, 0) contro 5,17 in C1-bis e C1-ter; Germany caduta 8 volte (6 partite su 6), Southern Italy 5; territori dell'Asse a
fine partita 1 (prima 27-29); reddito tedesco R4 20,5 contro 43,5. Alleati Stratega VC 3,83 (prima 4,83 / 5,0), Russia caduta 5/6
(prima 3/6, 4/6), France R1 6/6 come sempre.
- **Cause (dai diari, non tarato)**: (1) **guarnigioni congelate**: `Difesa.Piano.trattenute` tiene il presidio di OGNI territorio
  difeso, anche "tiene gia'" (50-93 unita' tedesche per turno fuori dagli attacchi e dal non combattimento di Hard): l'esercito
  tedesco non attacca piu'; (2) **difesa di Hard tolta**: Hard comprava 21 PU/turno di difesa per la Germania (C1-ter), il piano 0,6
  (PU_difesa = 0 in 89/112 turni dell'Asse, 171/192 degli Alleati; media 1,85 / 0,92; massimo 15 / 21); (3) **acquisti mai fatti
  quando i rinforzi arrivano a 12** (`max_unita_per_territorio` conta rinforzi + acquisti: con 12 rinforzi gli acquisti sono 0; 11
  casi di territori con fabbrica propria difesi sotto soglia, es. Germany R6 tenuta 0% con 12 fanterie e nessun acquisto);
  (4) acquisti solo nella fabbrica del territorio (deviazione dal punto C): dei territori minacciati sotto soglia 718 su 856 non
  hanno una fabbrica propria (Asse 202 senza fabbrica + 70 con fabbrica di un alleato su 368; Alleati 516 + 9 su 578).
- Difesi persi al turno dopo: Asse 57/520 (capitali 11/170, LLM 16/78, motore 30/272), Alleati 35/303 (capitali 0/46, LLM 13/48,
  motore 22/209); irrinunciabili persi 40/342. Calibrazione della stima di difesa: errore medio **29,4 punti** (criterio <= 20: NO),
  troppo pessimista sotto il 20% (585 stime: 1% → reale 58%). Tetto strategia: superato in 268/304 turni ma **mai limitante** (riserve
  chieste sempre < PU_strategia; strategia 58-69% dei PU contro il 30% fisso di prima). Tracciamento: 6 cali >= 30 punti, tutti
  "tenuta: contrattacco nemico aumentato" (Holland Belgium: 13 unita' contate spostate, 2 perse).
- Offensive/sbarchi eseguiti dal motore 0/4, artefatti 1/24 (4%).

### Step C2-bis — difesa di Hard, budget dinamico sopra la difesa, piano C2 in ombra (2026-11-10)

Decisione di Matteo dopo la [smoke] del C2: la difesa torna a Hard, il budget delle operazioni si costruisce sopra. Vedi
"Difesa di Hard e budget dinamico (step C2-bis)". File: nuovi `ai/pro/ProDefenseLists`, `ProStrategyBudget`, test
`ai/pro/StrategyBudgetDefenseTest` (4, al posto di `DefensePlanPurchaseTest`); tolti `ai/pro/ProDefensePlan` e
`ProTuning.defensePlan`; modificati `ProTuning` (+`strategyCapPercent`, `defenseLists`, vuoti), `ProPurchaseAi` (difesa di Hard,
tetto degli ordini dopo la difesa, sacrificabili/irrinunciabili in `prioritizeTerritoriesToDefend`, `purchaseDefenders`,
`placeDefenders`), `ProNonCombatMoveAi.prioritizeDefendOptions`, `ProDecisionRecorder.strategyBudget`, `ProPlusTuning`,
`ProPlusAi` (niente guarnigioni del piano, niente `playDefense`), `ProPlusStrategaAi` (`Difesa.fineTurno`), `Difesa` (ombra,
limiti separati, fabbriche vicine, `registraBudget`), `DiaryRecorder`, `Stratega` (testo dei vincoli), prompt v5,
`stratega-llm.json`, `ConfrontoSmoke`, workflow (semi 1001-1006). Test locali: 535 test AI di game-core (golden Hard, `NudoHardTest`,
`DiaryNeutralityTest` compresi; quest'ultimo fallito 1 volta nella suite, verde 2/2 da solo: instabilita' nota) + autoplay + `:ai` verdi.

#### Autoplay in CI (run 42890953654, commit 81e89b0, tutto verde, 12 partite [smoke] semi 1001-1006)
12/12 completate, 144/144 round decisi dall'LLM, 0 ripieghi, 208 chiamate, **$3,63** ($0,30 a partita).

| Metrica | C1-ter (42848125217) | C2 (42868691448) | C2-bis |
|---|---|---|---|
| VC R12 Asse Stratega (semi) | 5,17 (5,5,7,7,3,4) | 0,33 | **4,17** (4,4,3,3,5,6) |
| Capitali dell'Asse cadute | 0 | 13 | 2 (Southern Italy R9 e R10, seme 1004) |
| VC R12 Alleati Stratega | 5,00 | 3,83 | **5,00** (4,6,4,7,4,5) |
| Capitali alleate cadute | 12 (France R1 6/6 + Russia 6) | 11 | 10 (France R1 6/6 + Russia 4/6) |
| PU di difesa di Hard, Germania (media per turno) | ~21 | 0,6 | 20,3 |

- **Paracadute**: Alleati uguali a C1-ter; Asse −1 VC (Welch: errore ~0,8, IC 95% ~±1,8: dentro il rumore, ma la direzione e'
  negativa) e Southern Italy caduta in una partita (R8 Italia: 26 PU tutti nella difesa di Hard, 0 → 3 unita', presa al R9: difesa
  di Hard, non unita' tolte dalle operazioni). Il crollo del C2 e' sparito.
- **Budget**: operazioni 1-3% dei PU per nazione (mediana 0%, massimo 17-58%): con poche offensive le riserve sono quasi nulle;
  difesa di Hard Germania 20,3, Italia 8,4, URSS 11,4, UK 4,4, USA 3,8 PU per turno; turni con difesa 0: USA 53/72, UK 42/72,
  Germania 21/72. Il tetto 70% trattiene PU in 27 turni su 336 e **non limita mai** le riserve (0 turni con obbligati non comprati).
- **Ombra contro Hard** (1.558 territori minacciati valutati, esito al turno dopo): ombra difende / Hard non rinforza 666 (tenuti
  88%); ombra difende / Hard rinforza 263 (98%); ombra sacrifica / Hard non rinforza 539 (67%); ombra sacrifica / Hard rinforza 90
  (76%). Calibrazione della stima in ombra (tenuta senza rinforzi): errore medio **50 punti**, molto pessimista (0-19% → reale 74%
  su 912 stime). Fabbriche vicine: 277 territori con acquisti vicini, 99 arriverebbero alla soglia al turno dopo.
- Offensive/sbarchi eseguiti dal motore 2/11 (18%, criterio 30%: NO); artefatti C1-C5 4/54 (7%: SI'); lancio → round dopo per
  le offensive mediana 18,5 punti (criterio 15: NO); calibrazione del motore al lancio: offensive 99% → reale 0% (7), tenute 99%
  → 72% (36). Irrinunciabili difesi e persi al turno dopo 32/414.

### Step R0 — diagnosi dei -1,8 VC dell'Asse Stratega (2026-11-10, lavoro notturno autonomo)

Scopo: capire da dove vengono i ~-1,8 VC dell'Asse Stratega rispetto a Hard vs Hard (smoke 42890953654: 4,17 contro 5,94) prima di
correggere altro. Nessuna correzione di comportamento: due interruttori (default acceso), modalita' `[diagnosi]`, sezione "Diagnosi
Stratega (R0)". Vedi "Interruttori di diagnosi dello Stratega (step R0)" e "Modalita' diagnosi" nella sezione dell'autoplay.
File: nuovi `ai/proplus/StrategaInterruttori`, autoplay `ConfrontoDiagnosi`; modificati `ProPlusTuning.defenseLists`,
`StrategaCandidati.calcola`, `StrategaFuoriLista.valida`, autoplay `AutoplayOptions` (`--stratega-spento`), `AutoplayRunner`,
`Riepilogo` (`chiave_llm`, `stratega_spento`), `RiepilogoGenerale` (etichetta, sezione), workflow (`[diagnosi]`). Hard, Pro+ (AI) e le
altre voci invariate. `avvia.bat` e `aggiorna.ps1` NON toccati.


#### Autoplay in CI (run 42915599025, commit 9d73dd4, tutto verde, 50 partite [diagnosi] semi 1101-1110)
50/50 completate, 0 eccezioni nei log, costo LLM **7,99 $** (tetto 15). Cancello R0: SI'. Asse, VC R12 (media ± ds, min-max),
reddito finale, capitali dell'Asse cadute (totale su 10 partite):

| Configurazione | VC R12 | Reddito finale | TUV perso | Capitali cadute |
|---|---|---|---|---|
| a Hard / Hard | 5,70 ± 1,64 (2-8) | 66,1 | 884 | 1 |
| b Stratega senza chiave | 5,50 ± 1,43 (4-7) | 62,0 | 849 | 3 |
| c Stratega LLM | 4,00 ± 1,63 (2-6) | 35,8 | 871 | 5 |
| d Stratega LLM senza liste | 4,70 ± 1,83 (2-8) | 50,0 | 894 | 7 |
| e Stratega LLM senza tenute | 5,50 ± 1,08 (4-7) | 55,6 | 894 | 3 |

Differenze VC R12 (IC 95% Welch; con 10 semi si distinguono solo ~1,2 VC o piu'): b − a −0,20 [−1,65; 1,25] include lo 0;
**c − a −1,70 [−3,24; −0,16] esclude lo 0** (reddito −30,3 [−53,7; −6,9] esclude lo 0); d − c +0,70 [−0,93; 2,33] include lo 0;
**e − c +1,50 [0,18; 2,82] esclude lo 0**; e − a −0,20 include lo 0. `ControlloTuning` di b: 449.743 domande, **0 differenze**,
949 risposte "operazione" (il tetto della strategia 70%, inerte senza operazioni).
- **Regole del prompt applicate**: b NON e' distinguibile da a ⇒ il percorso Stratega senza LLM e' Hard, nessuna correzione "b" in R1.
  e migliora c (+1,5 VC, esclude lo 0); d migliora c di +0,7 (non distinguibile). **Default NON cambiati: decide Matteo.**
- Perche' (dai riepiloghi): in c l'LLM avvia quasi solo tenute (33 tenute, 4 offensive in 10 partite; d: 33/2; e: 0/4) e le unita'
  tenute fuori dagli attacchi di Hard all'acquisto sono **2.144 in 99 turni** (c), 1.726 in 80 (d), **58 in 13** (e): le tenute
  bloccano l'esercito dell'Asse (presidio + rinforzi interi, OC:457-474), da qui il reddito −30 e le VC −1,7. E' il punto A8 di R1.

### Step R1 — correzioni del gruppo A (+ B5-B8, D6, linea di base a regole) (2026-11-10, notte)

Vedi "Correzioni dello Stratega (step R1, gruppo A)" e la modalita' `[correzioni]`. File: nuovi `ai/proplus/StrategaRegole`;
modificati `ai/pro/AbstractProAi` (hook protetto `forgetStoredCombatMove`/`hasStoredCombatMove`, mai chiamato da Hard),
`ProPlusAi`, `ProPlusStrategaAi`, `OperazioniCongiunte`, `StimaUnica`, `Stratega`, `StrategaCandidati`, `StrategaFuoriLista`,
`StrategaDiario`, `StrategaConfig` + `stratega-llm.json`, `DecisoreOperazione`; autoplay `--stratega-regole`, `ConfrontoDiagnosi`
(contatori, g contro c), `ConfrontoSmoke` (paracadute fuori dalla calibrazione), workflow `[correzioni]`. Hard e le altre voci
invariate; `avvia.bat` e `aggiorna.ps1` NON toccati.
- Test locali (JDK 25, mirror Google): `:game-core:test --tests 'games.strategy.triplea.ai.*'` + `:ai:test` + `:proplus-autoplay:test`
  **581, 0 falliti** (golden Hard `HardPriorityGoldenTest` e `HardNeutralityGoldenTest`, `NudoHardTest`, `DiaryNeutralityTest`
  compresi). Nuovi in `StrategaLlmCompletoTest`: chiamata fallita ripetuta dalla nazione successiva e round chiuso dopo 2 fallimenti
  (A7), impegno di una conquista/costa mai abbassato dallo storico delle tenute (A3), guardia della capitale fissata al lancio e
  invariata con una minaccia nuova (A5), candidati tenuta con `tenuta_hard_da_solo_pct` < soglia e guadagno >= 5 (A8), linea di base
  a regole (annulla < 30%, continua, avvia per valore). `CoerenzaStimeTest.anEmptyTargetIsTaken...` aggiornato: con l'insieme
  eseguibile gli aerei non entrano in un territorio vuoto (presa 0 "solo aerei" invariata).
- Non verificato nel codice e quindi non toccato: nessuno dei punti A; i numeri di riga del prompt corrispondevano a f0f5e3f.

#### Autoplay in CI (run 42921405264, commit cebbd59, tutto verde, 40 partite [correzioni] semi 1101-1110)
40/40 completate, 0 eccezioni, costo LLM **4,90 $** (tetto 15). Stessi semi di R0.

| Configurazione | Lato | VC R12 | Reddito finale | Δ VC da Hard vs Hard (IC 95% Welch) |
|---|---|---|---|---|
| a Hard / Hard | Asse | 5,60 ± 1,26 | 61,6 | - |
| a Hard / Hard | Alleati | 5,40 ± 1,26 | 104 | - |
| c Asse Stratega LLM | Asse | 4,40 ± 0,97 | 40,5 | **−1,20 [−2,26; −0,14] esclude lo 0** (R0: −1,70) |
| f Alleati Stratega LLM | Alleati | 4,40 ± 0,70 | 91,1 | **−1,00 [−1,98; −0,02] esclude lo 0** |
| g Asse Stratega a regole | Asse | 4,00 ± 1,49 | 42,4 | −1,60 [−2,90; −0,30]; g − c −0,40 [−1,59; 0,79] include lo 0 |

- Hard vs Hard sugli stessi semi: 5,7 in R0, 5,6 in R1 (le simulazioni dell'AI restano casuali): la differenza c R1 − c R0 (+0,4)
  e' dentro il rumore.
- **A8 funziona sul costo**: unita' tenute fuori dagli attacchi di Hard all'acquisto (Asse) 2.144 in 99 turni (R0) → **638 in 75**;
  500 righe "trattenute ... solo" nel combattimento. Ma le VC restano sotto Hard: in R0 solo "senza tenute" (e) era alla pari.
- Operazioni: c 36 tenute + 5 offensive (tutte annullate), f 27 tenute + 3 offensive + 1 sbarco + 1 rinforzo, g 79 tenute + 6 offensive
  + 1 sbarco. **Menu vuoto** in 30/120 round (c), 56/120 (f), 32/120 (g). 0 tentativi falliti, 0 round senza LLM, 0 unita' contate e non
  mosse, piani di Hard ricalcolati 3 (c) / 8 (f) / 24 (g), 0 pause per paracadute (l'LLM ha sempre risposto).
- **La linea a regole non e' distinguibile dall'LLM** (−0,4 VC, include lo 0): con questi candidati l'LLM non aggiunge valore
  misurabile rispetto a una regola semplice; entrambi restano sotto Hard di ~1-1,6 VC.

### Step R2a-OMBRA — tenute spente di default + pianificatore di campagna in ombra (2026-11-11)

Vedi "Tenute spente e campagne in ombra (step R2a)" e la modalita' `[ombra]`. File: nuovi `ai/proplus/CampagnaOmbra`, test
`CampagnaOmbraTest`, autoplay `ConfrontoOmbra`; modificati `StrategaInterruttori` (default per interruttore, `accendi`, `OMBRA`),
`ProPlusAi` (chiamata all'acquisto), `ProPlusStrategaAi` (fine turno), `Stratega.diarioTurnoOmbra`, `StrategaDiario` (`ombra` nel
riepilogo), `stratega-llm.json` (`campagna_ombra`), `prompt-stratega-v5.md` (tenute), autoplay `AutoplayOptions`
(`--stratega-acceso`), `AutoplayRunner`, `Riepilogo` (`stratega_acceso`), `RiepilogoGenerale`, `ConfrontoDiagnosi` ("[con x]"),
workflow `[ombra]`; test `NudoHardTest` (+1: Stratega senza chiave con l'ombra accesa), `StrategaLlmCompletoTest` (default delle
tenute), `AutoplayTest` (+1). Hard e le altre voci invariate; `avvia.bat` e `aggiorna.ps1` NON toccati.
- Test locali: `:game-core:test --tests 'games.strategy.triplea.ai.*'` + `:ai:test` + `:proplus-autoplay:test` **589, 0 falliti**
  (golden Hard, `NudoHardTest` 3 compreso "Stratega senza chiave", `DiaryNeutralityTest`). Nel turno "Stratega senza chiave" le sole
  risposte diverse da Hard sono il tetto della strategia (inerte senza operazioni) e la capitale sempre tra gli irrinunciabili
  (comportamento del C2-bis, gia' misurato in R0 come risposte "operazione": b − a −0,2 VC).
- Prove locali (Stratega simulato, 3 round): Asse 83 s, Alleati 63 s (R1 locale 89 s): nessun rallentamento misurabile; stato
  dell'ombra 6,9 KB per alleanza; blocco in ogni turno; rilascio del presidio visto (Novgorod R1 caso c → R2 caso a).

#### Autoplay in CI (run 42976494562, commit f9b7eae, tutto verde, 30 partite [ombra] semi 1101-1110)
30/30 completate, 0 eccezioni, 0 errori dell'ombra, costo LLM **3,28 $** (tetto 15). Durata media: Hard vs Hard 286 s, c 452 s (R1
488, −7%), f 428 s (R1 410, +4%): entro +30%. Blocco dell'ombra in **120/120** round per alleanza.

| VC R12 del lato | R2a (tenute spente) | Hard vs Hard (stessa run) | Δ da Hard [IC 95% Welch] | R1 (stessi semi) | Δ da R1 [IC 95%] |
|---|---|---|---|---|---|
| Asse Stratega (c) | 5,70 ± 1,34 | 6,10 | −0,40 [−1,55; 0,75] include lo 0 | 4,40 | **+1,30 [0,20; 2,40] esclude lo 0** |
| Alleati Stratega (f) | 4,90 ± 1,29 | 4,90 | 0,00 [−1,13; 1,13] | 4,40 | +0,50 [−0,49; 1,49] |

- **Parte 1 conferma R0**: con le tenute spente lo Stratega torna alla pari con Hard su entrambi i lati (la stima dice "non
  distinguibile", ~±1,1 VC con 10 semi), e l'Asse migliora rispetto a R1 oltre il rumore.
- **Ombra, candidati fattibili** (somma R1-R12 su 10 partite; valutati: Asse 643, Alleati 823): Asse 138 / 133 / 98 ai margini
  60 / 70 / 80, Alleati 109 / 92 / 88. Obiettivi piu' frequenti: Asse France R1 (10/10 a 60 e 70), poi Novgorod, Volgograd, Egypt;
  Alleati Germany, Poland, Egypt, France (nessuno al R1). Quota PU richiesta media 0-60%. Non monotono in qualche round (es. Alleati
  R6: 23 fattibili a 80 contro 20 a 70): la campagna si ferma alla prima tappa che blocca e lo scarto "colmabile con acquisti" cambia
  con la tappa, quindi i margini non sono annidati (difetto noto dell'approssimazione).
- **Previsioni**: difensori a +1/+2/+3 round mediana dell'errore Asse 33 / 51 / 70 TUV, Alleati 85 / 124 / 155 TUV (210-410% del
  reale); **sovrastimati nel 89-96% dei casi** (rinforzi confinanti e acquisti nemici contati che non arrivano). Reddito: mediana 2-6
  PU (7-21%); forza propria 21-47 TUV (7-15%).
- **Perdite delle battaglie reali** (prima tappa prevista, Asse 210, Alleati 187): reale <= prevista nel **98-100%** a tutti i margini
  (attese ~60/70/80%): le perdite previste sono molto pessimiste e i tre margini non si distinguono.
- **Regola 2.6** (territori classificati / attaccati / persi nel turno nemico dopo; presidio previsto / unita' lasciate da Hard, medie):
  Asse a 714 / 1% / 0% / 0 / 2,5; b 804 / 13% / 10% / 0,1 / 3,4; c 137 / 22% / 14% / 7,0 / 6,9. Alleati a 472 / 0% / 0% / 0 / 1,4; b 535 /
  37% / 33% / 0,1 / 2,5; c 195 / 34% / 27% / 9,7 / 12,9. Il caso a) e' affidabile (quasi mai attaccato); nei casi b) gli Alleati perdono
  1 territorio su 3 (retrovie accettate); nel caso c) Hard lascia in media quanto il presidio previsto (Asse) o di piu' (Alleati).
- Le liste dell'errore nei riepiloghi sono potate a 200 voci per chiave e alleanza (le tabelle contano fino a 1.957 confronti; i file
  `campagna-ombra-*.json` li hanno tutti: 2.167 per gli Alleati a +1).

### Step R2a-BIS — due misure in ombra: previsioni ricalibrate e retrovie di Hard (2026-11-11)

Vedi "Misure in ombra R2a-bis". Nessun effetto sul gioco, nessuna chiave API (costo 0). File: nuovi
`ai/proplus/CampagnaOmbraMisure`, autoplay `OmbraDettagli`; modificati `CampagnaOmbra` (flusso v2, tre modelli, punte, Misura 2,
persi/ripresi; `fineTurno` ora solo con l'ombra accesa), `stratega-llm.json` (`campagna_ombra.r2a_bis` con l'origine di ogni
valore), autoplay `Riepilogo` (`ombra_dettagli`), `ConfrontoOmbra` (`writeBis`), workflow `[ombra]` (b1/b2 senza chiave); test
`CampagnaOmbraTest` (+4 e controllo del calcolatore), `AutoplayTest` (+1). Hard e le altre voci invariate; `avvia.bat` e
`aggiorna.ps1` NON toccati.
- Verificato nel codice: `AggregateResults.getResults()` esiste solo nella versione a lista; quella a contesto
  (`BoundedContextAggregateResults`) tiene le simulazioni in un campo privato `runs` ⇒ letto per riflessione (come i campi di
  `BattleRecord` in R2a), nessun codice upstream toccato. Nella partita locale tutte le 54 tappe col calcolatore hanno letto le
  perdite per simulazione dalla lista (implementazione di default).
- Test locali (JDK 25, mirror Google solo in sandbox): `:game-core:test --tests 'games.strategy.triplea.ai.*'` + `:ai:test` +
  `:proplus-autoplay:test` **591, 0 falliti** (golden Hard 1+2, `NudoHardTest` 3 compreso "Stratega senza chiave = Hard" con
  l'ombra accesa, `DiaryNeutralityTest` 3, `CampagnaOmbraTest` 7 compreso "ombra accesa = ombra spenta").
- Prova locale (Asse Stratega senza chiave vs Hard, seme 1101, 3 round): 74 s con l'ombra, 86 s con l'ombra spenta (rumore: nessun
  rallentamento misurabile); 56 chiamate al calcolatore in 3 round; 0 eccezioni. Hard sposta davvero unita' dal fronte ovest alla
  Germania (classe "mossa nel turno"), verificato con il territorio di partenza nelle righe.

#### Autoplay in CI (run 42994455013, commit 733d975, tutto verde, 20 partite [ombra] senza chiave, semi 1101-1110)
20/20 completate, 0 eccezioni, 0 errori del calcolatore, costo API 0. Durata media b1 (Asse Stratega senza chiave) **309 s**, b2
(Alleati) **382 s**: contro la run 42976494562 −32% / −11% rispetto a c/f (LLM), +8% / +34% rispetto a Hard vs Hard (286 s): entro
+50%. Chiamate al calcolatore 155 (Asse) e 173 (Alleati) a partita, tutte con le perdite lette per simulazione dalla lista.
- **1.2 difensori** (mediana con segno / assoluta, TUV): Asse +1/+2/+3 M0 28/30, 45/48, 63/65; **M1 0/7, 3/9, 3/9**; M2 2/9,
  6/15, 14/28,5. Alleati M0 88/88, 126/127, 160/160; **M1 0/15, 0/18, 0/20**; M2 0/15, 3/21, 5/30. M1 (persistenza) e' il migliore
  in 46 righe su 48 per tipo e guerra; M0 sovrastima ovunque (capitali e fabbriche alleate +120-220 TUV). Quota M2 osservata
  ≈ −0,05 (limitata a 0): i difensori NON crescono dopo la previsione; M2 resta peggiore di M1 solo per la quota iniziale 0,5
  delle prime verifiche e per i casi "guerra non ancora in corso".
- **1.3 contrattacco** (tenuta stimata ⇒ tenuti davvero): Asse 0-20% 348 territori ⇒ 59%, 20-40% ⇒ 74%, 40-60% ⇒ 100%, 60-80% ⇒
  95%, 80-100% ⇒ 99%; Alleati 0-20% 344 ⇒ 38%, poi 92-100%. La fascia 0-20% e' quasi tutta di territori presi e lasciati vuoti
  (tenuta stimata 0); sopra il 20% la stima e' pessimista. Forza impegnata / massima in portata (attaccati): Asse capitale 63%, VC
  79%, fabbrica 71%, altro 33%; Alleati 13% / 51% / 42% / 31%.
- **1.4 perdite** reali sotto P60/P70/P80 del calcolatore: Asse 60% / 75% / 81% (95 battaglie), Alleati 61% / 74% / 80% (145):
  **calibrati** (R2a con i fattori: 98-100%).
- **1.5 fattibili** (somma R1-R12): Asse v2 314 / 309 / 300 su 636 contro M0 135 / 106 / 72; Alleati v2 267 / 258 / 259 su 831 contro
  M0 135 / 118 / 83. Modello usato M1 in 556/636 e 742/831 (M2 solo nei primi round, prima di 10 verifiche).
- **Misura 2** (unita'-turno / TUV per round della nazione): "ferma davvero" quasi nulla: Germania a 0,1/0,4, b 0,1/0,5; Italia ~0;
  Alleati ≤ 0,1. Nelle retrovie Hard lascia soprattutto unita' **mosse nel turno** (Germania b 10,3/38,5, Russia b 11,0/41,0),
  appena piazzate (Germania a 3,8/14,0) e antiaeree; "bloccate" Germania b 4,3/15,9 (isole, Finlandia). Il guadagno di "liberare le
  retrovie" e' quindi trascurabile: Hard non lascia unita' ferme dietro.
- **Caso b persi** (piu' frequenti): Asse Greece 7 (ripresi 1), Rostov 6 (4), Libya/Tobruk 5 (0); Alleati Smolensk 16 (ripresi 14),
  Belarus 14 (6), Rostov 14 (5), Bryansk 12 (10), Karelia 10 (2), Archangel 9 (1); unita' di Hard alla caduta 0,1-1,5.

### Step R2b IMPEGNO — prima campagna che AGISCE (2026-11-11)

Vedi "Impegno (step R2b)" e la modalita' `[impegno]`. Motivo (run 42976494562 e 42994455013): le offensive dello Stratega venivano
annullate quando la stima ricalcolata scendeva (6 su 8) e la fattibilita' a piu' round non regge (al round stimato fattibile 19% Asse
/ 3% Alleati); reggono le previsioni a 1 round (M1) e il calcolatore sulle forze reali del turno ⇒ un impegno di DIREZIONE che dura,
senza date ne' annullamenti per stima. File: nuovi `ai/proplus/Impegno`, test `ImpegnoTest`, autoplay `ConfrontoImpegno`; modificati
`StrategaInterruttori` (`IMPEGNO`, default dal file dati), `CampagnaOmbra` (solo metodi nuovi: `fronti`, `obiettivoPer`,
`valutaImpegno`), `ProPlusAi` (acquisto, `playCommitment` nel non combattimento, piazzamento), `ProPlusTuning` (ordini dell'impegno,
tetto vuoto nel turno con ordini), `OperazioniCongiunte` (`forzaBersaglio`, `forzaUnBersaglio`, `sogliaForzata(proData, t)`),
`StrategaDiario` (`impegno` nel riepilogo), `Stratega.registra` + `ProfiloStratega.impegno` + `StrategistPanel` (casella "Impegno"),
`stratega-llm.json` (`impegno`), autoplay `RiepilogoGenerale`, `AutoplayTest` (+1), workflow `[impegno]` (+ campo `acceso` della
matrice). Hard e le altre voci invariate; `avvia.bat` e `aggiorna.ps1` NON toccati.
- Scelte fatte da solo (documentate): "durata minima 3 round negli altri casi" = rotta assente e capitale in caso c chiudono l'obiettivo
  solo dopo 3 round (prima: sospensione nel turno / si continua col presidio della capitale tolto dai PU); "quanto serve a capitale e
  fabbriche in caso c" = costo del presidio minimo 2.6 MANCANTE (le unita' proprie presenti contano prima); "perso" per
  l'instradamento = vittoria del contrattacco realistico oltre `soglia_sicurezza_raduno` 40 (la soglia gia' usata per i raduni);
  vittoria e P80 dell'attacco forzato dal calcolatore con 100 simulazioni; unita' "dell'operazione" = comprate (per id) + quelle in
  caso a/b a inizio turno + quelle instradate (seguite per id da li' in poi); perdite "in viaggio" = unita' seguite vive a fine turno
  e sparite all'inizio del turno dopo (cioe' nei turni nemici).
- Prove locali (seme 1101/1102, senza chiave): Asse 3 round 57 s (obiettivi France R1 presa, Egypt R2 presa dall'Italia, poi Russia;
  attacchi forzati vinti su France, Alexandria, Egypt, Baltic States), Alleati 4 round 70 s (Russia su Poland; Stati Uniti e Regno
  Unito senza obiettivo: capitale in caso c o nessun candidato via terra). Visti: Hard scarta un bersaglio forzato per `defensive_stance`
  (la forzatura non scavalca la postura difensiva di Hard); Hard puo' attaccare un forzato con meno unita' di quelle contate (soglia 30%).

#### Autoplay in CI (run 43023379267, commit 89ee22b, tutto verde, 30 partite [impegno] senza chiave, semi 1101-1110)
30/30 completate, 0 eccezioni, costo API 0. Durata media: a Hard vs Hard 353 s, c1 311 s (**−12%**), c2 334 s (**−6%**): entro +50%.

| VC Asse | R4 | R8 | R12 | Δ R12 da (a) [IC 95% Welch] | Reddito R12 Asse / Alleati | TUV R12 Asse / Alleati |
|---|---|---|---|---|---|---|
| a Hard / Hard | 4,40 | 5,80 | 5,60 ± 1,1 | - | 63,1 / 102,8 | 1015 / 1565 |
| c1 Asse Stratega + impegno | 5,00 (+0,60 [−0,04; 1,24]) | 5,20 (−0,60 [−1,60; 0,40]) | 5,40 ± 2,1 | −0,20 [−1,78; 1,38] include lo 0 | 53,9 / 111,3 | 848 / 1604 |
| c2 Alleati Stratega + impegno | 4,40 (0,00) | 5,70 (−0,10) | 6,40 ± 1,4 | +0,80 [−0,40; 2,00] include lo 0 (peggio per gli Alleati) | 74,0 / 91,1 | 1168 / 1421 |

- Citta' passate di mano entro R12 (a / c1 / c2, partite su 10, round mediano): Mosca 2 R8,5 / 5 R9 / 7 R8; Stalingrado 9 R8 / 6 R9 / 9 R9;
  Leningrado 10 R5 / 10 R5 / 9 R5; Egitto 6 R3 / 8 R1 / 6 R3; Parigi 10 R1 in tutte; Berlino mai; Roma 0 / 1 R8 / 1 R7.
- Obiettivi (c1): Germans France 10, Novgorod 7, Russia 8, Volgograd 4, Egypt 1; 17 presi (France R1 x8, Novgorod R3-R5 x6, Russia R7 e
  R9, Volgograd R10); chiusi per "capitale in caso c" 9, "non piu' del nemico" 3; durata media 2,6 round. Italians Egypt 16 (presa 9
  volte, R1-R4), cambi: capitale c 8, non piu' del nemico 6, rotta assente 5. (c2): Russians Poland 8 (presa 3), chiusi 10 volte per
  capitale in caso c; British Egypt 6 (riconquistata 6 volte R3-R6), Novgorod 8; Americans obiettivi scelti ma mai presi.
- **PU all'operazione solo 24% (Asse) e 18% (Alleati) dei PU dei turni**, non 70%: obiettivo presente in 144/240 turni dell'Asse e
  153/360 degli Alleati; **capitale propria in caso c (2.6) in 111/240 turni dell'Asse e 87/360 degli Alleati** (niente obiettivo
  nuovo) e PU_op calato dal presidio mancante. La regola 2.6 classifica "c" la capitale molto spesso: e' il freno principale.
- Attacchi forzati: c1 107 (vinti 86, non presi 11, non attaccati da Hard 10); perdite reali <= P80 in 77/97, media 8,7 contro P80
  10,2 TUV. c2 62 (vinti 39, non presi 12, non attaccati 11); <= P80 44/51 (5,2 contro 11,1).
- Instradate per round (c1) 1-48 (picco R6), (c2) 2-8; unita' dell'operazione perse nei turni nemici: c1 fino a 5,5 unita' / 23,5 TUV
  per round (R8), c2 fino a 4,7 / 16,6 (R7).

### Step R2c PREPARAZIONE E PROGRAMMI — due fasi, correzioni di R2b, programmi USA e Regno Unito (2026-11-11)

Vedi "Preparazione e programmi (step R2c)". Motivo (run 43023379267): l'instradamento R2b portava a est le unita' di caso a/b che
coprivano dagli sbarchi (2.6 guarda solo la terra); la Russia sceglieva obiettivi non fattibili e svuotava Mosca (caduta 7/10 contro
2/10); attacchi forzati mandati da Hard con meno unita' di quelle contate; USA e Regno Unito con trasporti fermi e vuoti. File: nuovo
`ai/proplus/Programmi`; modificati `Impegno`, `ProPlusTuning` (2 hook), `ProTuning` (+2 hook di default vuoti), `ProPurchaseAi` (+1
chiamata), `ProCombatMoveAi` (+1 chiamata), `stratega-llm.json` (`impegno.r2c`), `ImpegnoTest`, autoplay `Monitor`
(`portate_regno_unito`), `ConfrontoImpegno` (sottosezione R2c), `AutoplayTest`, workflow `[impegno]` (semi 1101-1120). Hard e le
altre voci invariate (golden Hard, nudo = Hard, Stratega senza chiave = Hard, diario, ombra accesa = spenta: verdi).
- Scelte fatte da solo: base sicura cercata anche sulla via amica fabbrica → partenza (con la sola rotta prima della tappa, spesso
  1 territorio esposto, la base mancava quasi sempre: visto nella prima prova); in revisione si aggiungono solo unita' di TERRA (aerei
  no: atterraggio non verificato); Russia con obiettivo tenuto ma non piu' fattibile = sospesa nel turno (gioca come Hard), non chiusa;
  "trasporto utilizzabile" = entro 2 zone (un turno) dalle zone del porto; i trasporti vuoti tornano al porto anche prima della guerra
  (dalle zone della spola o entro 2 zone); prima della guerra i carichi restano fermi e tenuti al porto; forza da sbarco UK = 70% dei PU
  dopo presidi E campagna sull'Egitto; Persia presa con l'unita' confinante piu' economica non della capitale ne' dell'Egitto.
- B3: vedi la sezione (difesa urgente di Hard prima degli ordini: spiegata e registrata; riconoscimento per tipo: corretto).
- `Monitor`: il motore svuota la lista "scaricate" dei trasporti a fine movimento non di combattimento (`MoveDelegate`,
  `resetUnitStateAtEnd`), quindi le unita' portate nel Regno Unito si contano come unita' di terra della nazione comparse li' in un
  passo di movimento e assenti a inizio turno (anche in Scotland).
- Prove locali (sandbox, senza chiave): seme 1104 Asse 4 round 117 s (fasi ESECUZIONE su France/Egypt/Slovakia Hungary con attacchi
  forzati "ESEGUITO" alla revisione, PREPARAZIONE con base sicura Northern Italy, un "NON ATTACCATO DA HARD"); seme 1103 Alleati 7
  round 178 s contro Hard vs Hard 178 s: Russia "gioca come Hard" (nessun obiettivo fattibile), USA trasporti fermi vuoti a R7 5 contro
  16, 2+8 unita' portate nel Regno Unito a R5-R6, Persia presa, Iraq non attaccato (vittoria 10%).

#### Autoplay in CI (run 43058974168, commit c31ce23, tutto verde, 60 partite [impegno] senza chiave, semi 1101-1120)
60/60 completate, 0 fallite, costo API 0. Durata media: a Hard vs Hard 341 s, c1 357 s (**+5%**), c2 344 s (**+1%**): entro +50%.

| VC Asse | R4 | R8 | R12 | Δ R12 da (a) [IC 95% Welch] | Reddito R12 Asse / Alleati | TUV R12 Asse / Alleati |
|---|---|---|---|---|---|---|
| a Hard / Hard | 4,65 | 5,60 | 5,15 ± 1,7 | - | 57,0 / 109,2 | 875 / 1583 |
| c1 Asse Stratega + impegno | 5,00 (+0,35 [−0,07; 0,77]) | 5,60 (0,00) | 5,60 ± 1,8 | +0,45 [−0,66; 1,56] include lo 0 | 62,9 / 104,0 | 949 / 1498 |
| c2 Alleati Stratega + impegno | 4,60 (−0,05) | 5,45 (−0,15) | 6,00 ± 1,3 | +0,85 [−0,11; 1,81] include lo 0 (peggio per gli Alleati) | 69,8 / 96,3 | 985 / 1452 |

- Citta' passate di mano (a / c1 / c2, su 20, round mediano): Mosca 6 R9,5 / 9 R9 / 9 R10; Stalingrado 13 R8 / 14 R8 / 15 R7;
  Leningrado 19 R5 / 20 R5 / 20 R5; Egitto 12 R3,5 / 19 R1 / 13 R3; Parigi 20 R1 ovunque; Berlino mai; Roma 3 R8 / 2 R9,5 / 0.
- Fasi (c1): Germans 39 turni in PREPARAZIONE, 129 in ESECUZIONE, 43 obiettivi presi; Italians 53 / 81, 32 presi, 3 sospesi. Attacchi
  forzati c1 228: rivisti "eseguito" 170, "completato" 0, "rinunciato" 4, non attaccati da Hard 21, vinti 181. (c2): British 6/20,
  Egitto ripreso 12 volte; Russians 22 PREPARAZIONE, 7 ESECUZIONE, **16 turni sospesi "gioca come Hard"**, 3 presi.
- Russia (TUV / reddito): R4 351/24 (a), 339/25 (c1), 348/24 (c2); R8 301/15, 260/13, 293/12; R12 247/14, 192/13, **158/10**: con
  l'impegno degli Alleati la Russia a R12 ha comunque meno esercito di Hard vs Hard (Mosca 9/20 contro 6/20).
- USA (c2 contro a, medie per partita): trasporti fermi vuoti a fine movimento R8 12,6 contro 14,5, R12 18,2 contro 24,5; unita'
  portate nel Regno Unito per round 0,8-7,2 da R5 (a: 0-2,4 da R7); sbarcate in Europa occidentale simili; primo sbarco USA in Europa
  occidentale R7 contro R8 (20/20); prima testa di ponte tenuta 2 round R7 contro R6,5. Programma USA: 285 PU spesi su 694 PU dei
  turni (41%), per partita 25,8 fanterie, 11,5 artiglierie, 7,2 carri, 11,1 cacciatorpediniere, **4,5 trasporti** (gli altri ~22 li
  compra Hard con il resto dei PU: la regola del carico bilanciato vincola solo i PU del programma). Spola: 52 unita' caricate, 35
  scaricate nel Regno Unito, 29 rientri di trasporti vuoti per partita.
- Regno Unito: trasporti fermi vuoti come Hard (R12 10,0 contro 10,5); programma 147 PU su 461 (32%, presidi di Londra/Egitto prima);
  Persia presa in 20/20 partite, Northwest Persia 15/20; Iraq forzato 18 volte (16 vinti, 2 non attaccati da Hard).

### Step R3a SBARCO COORDINATO E TEATRI — teatri, sbarco coordinato, Nord Africa a tenaglia, tetto ai trasporti, Russia = Hard (2026-11-11)

Vedi "Sbarco coordinato e teatri (step R3a)" e "Scelte di R3a". Motivo (run 43058974168): il programma USA porta ~40 unita' a partita nel
Regno Unito ma l'esercito USA resta parcheggiato (Berlino mai, Roma 0/20), Hard sbarca a gocce e compra ~22 trasporti (18 fermi a R12),
nessuna pressione sul Mediterraneo, nessun obiettivo dopo l'Egitto, campagne russe inutili (3 obiettivi in 20 partite). File: nuovi
`ai/proplus/SbarcoCoordinato`, `ai/proplus/RegistroDecisioni`, test `SbarcoCoordinatoTest`, autoplay `RegistroLettura`, `ConfrontoR3a`;
modificati `Impegno` (campagne R3a, Russia senza campagne, chiamate a R3a, registro dei programmi e della spola, `diarioRighe`, `r3a` nel
riepilogo), `Programmi` (base dal teatro, `zoneSpolaVerso`, `fermiVuoti`, `distanzaMare` di pacchetto), `ProPlusAi` (trattenute
all'acquisto, `playCoordinatedLanding`), `ProPlusTuning` (`buysSeaTransports`, `amphibiousHeldUnits`), `ProTuning` (+2 hook di default =
Hard), `ProPurchaseAi` (+1 riga: opzioni senza trasporti se l'hook lo chiede), `ProCombatMoveAi` (+1 riga: unita' escluse dal carico
anfibio dell'hook), `ProPurchaseOptionMap` (`withoutSeaTransports`), `stratega-llm.json` (`impegno.r3a`), autoplay `Monitor` (regioni,
Nord Africa, teatro), `Riepilogo` (`impegno_decisioni`), `ConfrontoImpegno` (titolo + chiamata), `AutoplayTest` (+1 e titolo), workflow
`[impegno]` (semi 1121-1140). Hard e le altre voci invariate; l'Asse non cambia (R3a solo per Americans, British, Russians); `avvia.bat` e
`aggiorna.ps1` NON toccati.
- Test locali (JDK 25, mirror Google solo in sandbox): `:game-core:test --tests 'games.strategy.triplea.ai.*'` **574, 0 falliti** (golden
  Hard `HardPriorityGoldenTest`/`HardNeutralityGoldenTest`, `NudoHardTest` compreso "Stratega senza chiave = Hard", `DiaryNeutralityTest`
  diario on/off, `CampagnaOmbraTest` ombra accesa = spenta, `ImpegnoTest` 14, `SbarcoCoordinatoTest` 11), `:ai:test` 13, `:proplus-autoplay:test`
  31: 0 falliti.
- Prova locale (Europa 1940, Hard vs Alleati Stratega senza chiave con impegno, seme 1121, 7 round, 250 s, 0 eccezioni, 116 righe di
  registro): teatro NORD chiuso dal R1 (zona peggiore 70-100%: aerei tedeschi in portata delle zone 109/110 contro la sola scorta USA),
  SUD aperto al R4 ⇒ cambio a SUD, base Gibraltar (Morocco era dell'Asse); via libera e sbarco USA su Tunisia R5 (2 unita', vittoria 100%,
  tenuta 89,9%, presa e tenuta 2 round) e Morocco R6 (8 unita', presa, tenuta); rinforzi britannici 0 (nessun trasporto britannico nelle zone
  di Gibilterra); Regno Unito: Tobruk R1 → Libya R2-R6 (presa al R6), poi France dalla testa di ponte (R7); USA: Algeria (presa al R7); Asse
  senza territori in Nord Africa a fine R7; tetto attivo per gli USA in 5 turni su 7 (0 trasporti comprati in quei turni; R4 e R6 senza tetto
  Hard ne ha comprati 4 e 6).

#### Autoplay in CI (run 43088872425, commit 1ec2ead, tutto verde, 60 partite [impegno] senza chiave, semi 1121-1140)
60/60 completate, 0 fallite, costo API 0. Durata media: a Hard vs Hard 362 s, c1 366 s (**+1%**), c2 313 s (**−14%**): entro +50%.

| VC Asse | R4 | R8 | R12 | Δ R12 da (a) [IC 95% Welch] | Reddito R12 Asse / Alleati | TUV R12 Asse / Alleati |
|---|---|---|---|---|---|---|
| a Hard / Hard | 4,60 | 5,55 | 5,35 ± 1,3 | - | 57,0 / 106,5 | 912 / 1571 |
| c1 Asse Stratega + impegno (R2c) | 5,20 (+0,60 [0,24; 0,96] esclude lo 0) | 5,80 (+0,25) | 5,25 ± 1,8 | −0,10 [−1,10; 0,90] include lo 0 | 59,1 / 106,8 | 933 / 1518 |
| c2 Alleati Stratega + R3a | 4,70 (+0,10) | 5,60 (+0,05) | 5,55 ± 1,4 | +0,20 [−0,65; 1,05] include lo 0 (peggio per gli Alleati) | 63,4 / 101,7 | 997 / 1601 |

- Citta' (a / c1 / c2, su 20): Mosca 5 / 7 / 6; Stalingrado 16 / 16 / 16; Leningrado 20 ovunque; Egitto 13 R3 / 20 R1 / 10 R3; Parigi 20 R1;
  Berlino mai; **Roma 6 R9 / 1 / 0**. Germania c2 a R12 reddito 49,5 / TUV 759 contro 43,5 / 676 in (a): con R3a la Germania sta meglio.
- **Teatro** (c2, 240 round): NORD 220, SUD 20; aperti NORD 94, SUD 75 (spesso entrambi chiusi: NESSUNO_APERTO 105); cambi 6 (UNICO_APERTO 4,
  PUNTEGGIO_MAGGIORE 2); bloccati da ONDATA_IN_MARE 25, INERZIA 1.
- **Sbarchi coordinati USA**: 26 (NORD 19 in 13/20 partite, primo R9 mediano, 12,8 unita' per ondata, presi 19/19, tenuti 1 round 13, 2 round 7,
  perdite reali 0 / P80 1; SUD 7 in 4/20, presi 5, tenuti 2 round 5). Rinforzi britannici arrivati 14 volte (67 unita'), sbarchi UK da soli 4,
  completamenti 0. Attese (NORD): MANCA_TENUTA 100, NESSUN_BERSAGLIO 59 (prima della guerra), NESSUN_CARICO 41; (SUD) NESSUN_CARICO 8.
  Calibrazione: vittoria stimata 80-100% ⇒ presi 28/30 (93%); tenuta stimata 60-80% ⇒ tenuti 7/10, 80-100% ⇒ 15/15.
- **Unita' di terra a R12** (a / c2): USA base 0,1 / 9,7, patria 16,4 / 12,4, mare 0,7 / 7,2, Europa occidentale 9,2 / 5,3, Mediterraneo e Nord
  Africa 18,9 / 5,4; Regno Unito base 9,4 / 9,9, Europa occidentale **14,1 / 2,2**, Mediterraneo 7,6 / 5,1, altrove 18,6 / 30,1. La forza
  trattenuta alla base (USA + UK 7 a R1, 18,5 a R12) e i soli sbarchi coordinati mettono MENO truppe in Europa e nel Mediterraneo degli sbarchi
  "a gocce" di Hard (il Regno Unito non sbarca piu' con Hard dalla patria).
- **Nord Africa**: territori dell'Asse a fine R4/R8/R12 (a) 5,2 / 2,1 / 0,3, (c2) 4,1 / 0,1 / 0,1; Asse a zero 17/20 R9 (a) contro 20/20 **R7**
  (c2); reddito italiano R12 13,6 / 13,9 (nessun effetto sul reddito). Regno Unito: 50 obiettivi in Africa (Tobruk 19, Libya 16, Tunisia 10),
  47 presi; USA: Algeria 1.
- **Trasporti** (a / c2): USA R12 26,0 (24,7 fermi vuoti) / 13,6 (8,9); UK 11,6 (11,0) / 5,9 (5,5). Tetto attivo 8,9 turni a partita per
  nazione, **0 trasporti comprati da Hard col tetto**.
- **Russia**: 0 obiettivi, 0 ordini, 0 forzature (= Hard); Mosca 6/20 contro 5/20.
- **Registro**: 2.780 decisioni in 20 partite + 870 esiti; tutti i 12 tipi presenti.

### Step PARTITA COMPLETA - PROVA — quanto dura una partita giocata fino alla vittoria (2026-11-11)

Solo misura: nessun cambio al codice di gioco, a Hard, allo Stratega o all'impegno. Motivo: in oltre 200 partite a 12 round nessuna
vittoria (si misurava sempre una partita a meta').
- **Scoperta**: su WW2 Europe 1940 2nd Edition **il motore non dichiara mai la vittoria**. I trigger `triggerAttachmentAxisVictory1` /
  `triggerAttachmentAlliedVictory1` hanno come `victory` il testo del messaggio; `TriggerAttachment.triggerVictory` lo cerca come chiave in
  `notifications.properties` della mappa, che non lo contiene (3 sole righe, dichiarazioni di guerra) ⇒ `getMessage` = null ⇒ niente
  `signalGameOver`. Vale anche nel client (non solo nell'autoplay, che in piu' non carica le risorse della mappa). Inoltre l'XML controlla
  la condizione a un solo fine round (TODO "For a complete round of play"), mentre le note della mappa chiedono di tenerla un round intero.
- Modifica (solo modulo `proplus-autoplay` e workflow): opzione `--fino-a-vittoria si`; classe `Vittoria` che, quando parte il passo di
  fine round (round N, tutte le nazioni hanno giocato), valuta le condizioni degli stessi trigger della mappa (stesso metodo del motore,
  `collectTestsForAllTriggers` con `ObjectiveDummyDelegateBridge`) e dichiara vincitrice l'alleanza la cui condizione e' vera a fine N-1 e
  a fine N ("round intero", per entrambe le alleanze come dicono le note della mappa); stallo al tetto (round o minuti) = uscita 0.
  `Tempi.per_round_s`; sezione `ConfrontoCompleta`; modalita' `[completa]` del workflow (vedi "Autoplay in CI"). Senza l'opzione il runner
  e' identico a prima (test `withoutTheOptionTheGameGoesOnToTheLastRoundAsBefore`).
- Test: `PartitaCompletaTest` (4, partite Hard vs Hard vere sulla mini-mappa `src/test/resources/minimap-vittoria.xml` = `minimap.xml` dei
  fixture con alleanze Axis/Allies, Total Victory spenta e un trigger di vittoria alleata vero dal round 3 senza messaggio nelle
  notifiche): la partita si ferma al **round 4** (condizione vera a fine R3 e R4), stallo con `--round 3`, comportamento normale senza
  l'opzione, sezione del riepilogo generale. Verifica a parte (test temporaneo non committato) sull'XML reale: condizioni false
  all'inizio, Asse vera con 8 VC alla Germania, Alleati veri con Berlino e Roma ai Britannici (con Berlino e Roma ai **Russi** a inizio
  partita e' falsa: la condizione e' "alleata della Francia" e la Russia non lo e' ancora; a partita avanzata si'). Partita reale locale
  (Hard vs Hard, seme 1101, `--round 2 --fino-a-vittoria si`): stallo al tetto, uscita 0, 31 + 20 s per round.
- `:proplus-autoplay:test` 35 (31 + 4), 0 falliti; `pmdMain`/`pmdTest` verdi; `spotlessCheck` del modulo segnala solo i 9 file preesistenti
  gia' noti (non toccati). Durata dei 4 test nuovi ~95 s.

#### Autoplay in CI (run 43099617725, commit 3a07e37, verde al 2° tentativo, 3 partite [completa] Hard vs Hard, semi 1101-1103, costo API 0)
Tentativo 1: build, test, release, 1101 e 1102 verdi; il job di 1103 non ha mai avuto un runner (nessuno step, annullato dopo 15 min
in coda) ⇒ "Re-run failed jobs" (tentativo 2, nessun push): 1103 verde, `autoplay-latest` ripubblicata con le 3 partite. 0 ERROR nei log.

| Seme | Esito | Round | Durata | s/round R1-R12 | R13-R24 | Condizione vera a fine round |
|---|---|---|---|---|---|---|
| 1101 | vittoria Alleati | 21 | 8 min 34 s | 28 | 19 | Alleati 20, 21 |
| 1102 | vittoria Asse | 16 | 4 min 48 s | 18 | 19 | Asse 12, 15, 16 |
| 1103 | vittoria Alleati | 22 | 11 min 06 s | 35 | 24 | Alleati 21, 22 |

- Nessuno stallo, nessuna partita oltre il round 22: i tetti 60 round / 120 minuti sono molto larghi. I round dopo il 12 sono piu' veloci
  (meno unita' dell'Asse). Media 8 min 09 s, massima 11 min 06 s.
- 1102: l'Asse aveva 8 VC a fine R12 (Mosca caduta al R8), li perde al R13 e li riprende: con la lettura dell'XML (un solo fine round)
  avrebbe vinto al R12 ⇒ alcune delle partite "nessuna entro 12 round" delle run precedenti erano vittorie non riconoscibili dal motore.
- 1101/1103: Alleati a 11 VC su 11; Roma cade al R20 (1101, Americans) e R17 (1103, British), Berlino al R18 (British) e R21 (Russians);
  Parigi passa di mano piu' volte tra R13 e R20.
- Stima CI per 60 partite complete (20 in parallelo, 3 ondate, +2 min di preparazione per job): 30-39 min, ~10 h di minuti runner.

### Step R4 STRATEGIA COMPLETA — assedio (Asse), snodo di Gibilterra e Africa (Alleati), reddito e bonus, partite complete (2026-11-11)

Vedi "Strategia completa (step R4)" e "Scelte di R4". Motivo: a 12 round nessuna versione batte Hard sui VC; l'Asse con impegno parte
meglio e poi cede (R5-R8); gli Alleati con R3a tolgono pressione (Roma mai presa, 101 attese per tenuta, SUD quasi mai aperto); una
partita finisce tra R16 e R21 ⇒ da ora la misura e' chi vince. File nuovi: `ai/proplus/ConfigR4`, `Reddito`, `Assedio`, `SnodoAlleati`,
test `StrategiaR4Test`; autoplay `MonitorR4`, `ConfrontoR4`, test `StrategiaR4AutoplayTest`. Modificati: `Impegno` (scelta R4, rinforzi,
bombardieri, spola italiana, Sudafrica, id del programma), `SbarcoCoordinato` (snodo R4, ondate con filtro, trasporti usati), `Programmi`
(porto/base italiani, spola USA solo programma, trasporti allo snodo), `ProPlusAi` (+bombardieri trattenuti), `ProPlusTuning` (+bombarda),
`RegistroDecisioni` (tipi e motivi), `StrategaInterruttori` (+2), `ProPurchaseOrders` (`Mandatory.factory` facoltativo), `ProPlanPurchase`
(fabbrica della categoria prima), `stratega-llm.json` (`impegno.r4`), autoplay `Vittoria` (due letture), `Monitor` (+`r4`),
`ConfrontoCompleta` (colonna XML, tabelle R4, niente sottosezioni oltre 12 partite), `ConfrontoImpegno` (non con partite complete),
`PartitaCompletaTest`, workflow `[completa]` (200 partite). Hard, Hard Beta e le altre voci invariate; interruttori spenti = R3a/R2c.
- Test locali (JDK 25, mirror Google solo in sandbox): `:game-core:test --tests 'games.strategy.triplea.ai.*'` **586, 0 falliti**
  (golden Hard, `NudoHardTest` con "Stratega senza chiave = Hard", `DiaryNeutralityTest`, `CampagnaOmbraTest` ombra accesa = spenta,
  `ImpegnoTest`, `SbarcoCoordinatoTest` = configurazioni c1/c2 di oggi, `StrategiaR4Test` 12), `:ai:test` 13, `:proplus-autoplay:test` 38,
  `:game-headed:test` 94: 0 falliti.
- Prove locali (Europa 1940, senza chiave): c1n seme 1143 (12 round): incursioni su Mosca dal R4 (13, 19, 19, 7 di danno; Mosca produce
  8, 5, 3, 3 unita'), 2 bombardieri persi al R7, Mosca presa al R8. c2n semi 1142/1144 (14 round): snodo Gibilterra, sbarchi Morocco R5,
  Libya/Tunisia R7, Sicily R9, Southern France R14 (15 unita'); attese per tenuta; Sudafrica 3 unita' a turno; Eastern Persia presa;
  sbarramento su Trans-Jordan. Prima versione: bombardieri usati e persi da Hard prima di arrivare alla base (corretto: tutti trattenuti
  con una base in portata) e trasporti USA che tornavano al porto lasciando 30+ unita' ferme a Gibilterra (corretto: restano allo snodo).

#### Autoplay in CI (run 43120375671, commit 60a628a, tutto verde: 202 job, 200 partite [completa] senza chiave, semi 1141-1180, costo API 0)
Tutte e 200 le partite finite con un vincitore (0 stalli, round 10-52), durata media 9-12 min. Vittorie del lato che cambia con IC 95% di
Wilson, test esatto di Fisher contro (a) e contro la versione attuale (senza l'interruttore R4):

| Configurazione | Asse / Alleati vince | Quota del lato | p da (a) | p nuova vs attuale | Round vittoria mediana (XML) |
|---|---|---|---|---|---|
| a Hard / Hard | 11 / 29 | - | - | - | 21 (20) |
| c1 Asse impegno (R2c) | 18 / 22 | Asse 45% [31; 60] | 0,162 | - | 19 (18) |
| c1n Asse impegno + assedio | **29 / 11** | Asse **73% [57; 84]** | **< 0,001** | **0,022** | 18 (16) |
| c2 Alleati impegno (R3a) | 26 / 14 | Alleati 35% [22; 50] | **0,002 (peggio)** | - | 23 (22) |
| c2n Alleati R3a + alleati_r4 | 22 / 18 | Alleati 45% [31; 60] | **0,022 (peggio)** | 0,494 | 23 (21) |

- **Assedio (A)**: unico blocco che migliora oltre il rumore. Mosca cade 31/40 (R9) contro 12/40 in (a) e 22/40 in c1; Stalingrado 36/40;
  esercito russo R12 18,7 contro 44,0; reddito tedesco R12 52,9 contro 39,8; VC Asse R12 6,2 contro 5,0. Raid: 54 PU a partita in
  bombardieri e scorta, danno medio 8,1 al R6, Mosca produce 6,9 (R6) / 3,2 (R8) contro 8,4 / 6,7; bombardieri persi 0,1-0,3 per round.
  Unita' nelle fabbriche catturate 57 a partita (a 38). Italia: territori dell'Asse in Africa R8 2,7 + 2,0 (a 1,6 + 1,1), 18 PU in navi a
  partita, obiettivi italiani attivi piu' a lungo (Mediterraneo 10,5 round contro 8,3). Costo: Parigi/Roma/Berlino cadono meno (15/13/11
  su 40 contro 31/30/29) perche' la partita finisce prima. Effetto separato dei tre pezzi (A1 bersagli, A3 raid, A4 Italia) NON misurato.
- **R3a in partite complete e' peggio di Hard** (c2: Alleati 35% contro 73%), cosa non visibile a 12 round. La Germania sta meglio (R12
  52,8 di reddito contro 39,8): le unita' alleate trattenute alla base e gli sbarchi coordinati tolgono pressione.
- **alleati_r4 (B)**: +4 vittorie su c2, non distinguibile (p 0,49), ancora sotto Hard. Snodo: AFRICA 119 round, FRANCIA 12, **MISTO 0**,
  attese **881**; sbarchi 127 ma 866 unita' sbarcate contro 2.380 di c2; Sudafrica 1.274 unita' comprate (31 a partita), neutrali presi 51,
  sbarramento attivo 511 turni. Nord Africa all'Asse a zero dal R9; unita' britanniche "altrove" (Africa/Medio Oriente) R16 42,7 contro 18,9
  di (a), in Europa occidentale 3,7 contro 20,6: il blocco B sposta l'esercito britannico fuori dall'Europa. Gibilterra all'Asse 12/40.
- Gibilterra dell'Asse (A4 facoltativo) non fatta. Lettura XML: vittoria in media 1-2 round prima delle note.

### Step R5 ALLEATI RIFATTI — interruttore alleati_r5 per USA e Regno Unito (2026-11-12)

Vedi "Alleati rifatti (step R5)" e "Scelte di R5". File nuovi: `ai/proplus/AlleatiR5`, test `AlleatiR5Test` (11); autoplay
`ConfrontoR5` + test (4). Modificati: `SbarcoCoordinato`, `Programmi`, `Impegno`, `SnodoAlleati`, `Reddito`, `RegistroDecisioni`,
`StrategaInterruttori`, `ProPlusAi`, `stratega-llm.json` (`impegno.r5`), autoplay `Monitor` (+`r5`), `ConfrontoCompleta`, workflow
`[completa]` (4 configurazioni x semi 1181-1220). Hard e le altre voci invariate (golden Hard, `NudoHardTest` con "Stratega senza
chiave = Hard", `DiaryNeutralityTest`, `CampagnaOmbraTest`, test R3a/R4 = interruttore spento: verdi).
- Test locali: AI di game-core + `:proplus-autoplay` **639, 0 falliti**; `:ai:test` 13. Prove locali: e1 seme 1181 10 round, e3 5 round
  fino a vittoria, nessuna eccezione.

#### Autoplay in CI (run 43180663316, commit 63642a1, verde, 160 partite [completa] senza chiave, semi 1181-1220, costo API 0)
160/160 concluse con un vincitore (0 stalli). Vittorie (IC 95% Wilson, Fisher sulle vittorie alleate):

| Configurazione | Asse / Alleati | Quota del lato | p | Round vittoria mediana |
|---|---|---|---|---|
| a Hard / Hard | 15 / 25 | Alleati 63% [47; 76] | - | 22 |
| e1 Hard / Alleati R5 | 30 / 10 | Alleati **25% [14; 40]** | **0,001 contro a (peggio)** | 24 |
| e2 Asse impegno+assedio / Hard | 27 / 13 | Asse 68% [52; 80] | - | 19 |
| e3 Asse assedio / Alleati R5 | 23 / 17 | Alleati 43% [29; 58] | 0,489 contro e2 | 21 |

- **alleati_r5 peggiora gli Alleati** (e1 −15 vittorie alleate contro Hard vs Hard). Sbarcate in Europa occidentale a partita 83 (a 130),
  Italia e isole 16 (27); Roma cade 14/40 (28/40), Berlino 10/40 (26/40), Mosca 31/40 (19/40); Russia R12 esercito 20,5 / reddito 7,2
  (43,2 / 15,9). Tedeschi in Europa occidentale R12 66,6 (62,6): nessuna pressione in piu'.
- Programma USA: quota PU 35%, UK 14%; sbarchi USA del registro 191 (presi 168, tenuti 1 round 81/166), logoramento UK 89 (presi 74,
  tenuti 1 round 13/74); attese dello snodo 20 a partita (manca carico 476, manca vittoria 190, nessun bersaglio 143 su 40 partite).
  **Spola senza controllo del contrattacco: 19,8 trasporti e 23 unita' del programma persi in mare a partita** (trasporti USA persi
  17,1 contro 6,8 di a). Gibilterra snodo dal R1 in 40/40, cade all'Asse in 20/40 (R19); battaglie navali decise 8, sotto soglia 23.
  UK: mare del porto non difeso in 339 turni (8,5 a partita: trasporti vietati). B5 falsa dal R3 (mediana), 19,4 unita' in Sudafrica.
- **Errore del calcolatore** in 13 partite R5 su 80 (1 per partita, 0 in a ed e2): `ConcurrentBattleCalculator` "Error while trying to
  set GameData" (ConcurrentModificationException / OptionalDataException nella copia in background: la partita veniva scritta mentre il
  calcolatore la copiava). Partite comunque concluse. Correzione: in `ProPlusAi` attesa della copia (`attendiCalcolatore`) prima delle
  scritture dell'acquisto e del piazzamento, solo con `alleati_r5` acceso (commit 739d86a). Secondo tentativo: run del commit successivo (stessa configurazione, semi 1181-1220).

#### Secondo tentativo (run 43202113717, commit ef05652, 159/160 partite, semi 1181-1220, costo API 0)
Stessi semi della prima run (il seme fissa solo i dadi: le partite sono diverse). 1 partita fallita (e3 seme 1181, dopo 80 s:
`IllegalStateException: Can't calculate while operation is still running!`, causata dall'attesa del calcolatore di 739d86a).

| Configurazione | Asse / Alleati (stalli) | Quota del lato | p | Unione delle due run |
|---|---|---|---|---|
| a Hard / Hard | 15 / 25 | Alleati 63% [47; 76] | - | Alleati 50/80 = 63% [52; 72] |
| e1 Hard / Alleati R5 | 22 / 17 (1) | Alleati 43% [29; 58] | 0,117 contro a | Alleati 27/80 = 34% [25; 45], **p 0,0005 contro a (peggio)** |
| e2 Asse impegno+assedio / Hard | 26 / 14 | Asse 65% [50; 78] | - | Asse 53/80 |
| e3 Asse assedio / Alleati R5 | 28 / 10 (2, uno e' la partita fallita) | Alleati 25% [14; 40] | 0,465 contro e2 | Alleati 27/80 contro 27/80 di e2, p 1,0 |

- **La correzione del calcolatore NON funziona**: errore "Error while trying to set GameData" in 7/40 partite e1 e 5/39 e3 (prima run
  13/80), 0 in a ed e2; in piu' 1 partita interrotta. Causa vera NON trovata: la copia avviene anche durante fasi non coperte dalle
  attese (le eccezioni sono ConcurrentModificationException e NoSuchElementException nella copia in background).
- e1: sbarcate in Europa occidentale 82 a partita (a 131), Italia e isole 23 (24); Roma cade 20/40 (28/40), Berlino 18/40 (25/40),
  Mosca 24/40 (17/40); trasporti USA persi 13,5 (a 6,2), del programma 17,3 + 22,5 unita' perse in mare; tedeschi in Europa
  occidentale R16 75 (a 59). Quota PU del programma USA 38%, UK 11%; attese dello snodo 19 a partita (manca carico 465).
- Verdetto (due tentativi, regola dello step): **alleati_r5 peggiora gli Alleati contro Hard** (unione p 0,0005) e non cambia nulla
  contro l'Asse con assedio. Resta spento di default.

### Step R6 SQUADRA DI GIBILTERRA — punto 0 (calcolatore), squadra USA, quota dell'Asse per configurazione (2026-11-12)

Vedi "Squadra di Gibilterra (step R6)" e "Scelte di R6". Motivo (80 partite di R5, run del commit ef05652): USA a Gibilterra con 2 unita'
a R5, un cacciatorpediniere ogni due round, carico bilanciato bloccato a round alterni, battaglia del mare valutata 35 volte e combattuta 1;
71 unita' sbarcate in Europa occidentale a partita contro 131 di Hard, Alleati 34% contro 63%.
- **Punto 0, causa trovata** (log delle partite R5 scaricati dalla release `autoplay-latest`): lo stato di Pro+ e' scritto nelle proprieta'
  della partita (`GameProperties.set`: una `HashMap` e la lista `ordering`, senza il lock della partita) mentre il calcolatore copia la
  partita in background (`ConcurrentBattleCalculator.setGameData`, asincrono, avviato da ogni `prepareData`) ⇒
  `ConcurrentModificationException` in `ArrayList.writeObject` o copia corrotta (`OptionalDataException`, `NoSuchElementException` alla
  lettura). Con una copia corrotta un worker fallisce, lo stream parallelo restituisce l'eccezione con gli altri worker ancora in corsa, il
  mutex si libera e la stima successiva trova un worker occupato ⇒ "Can't calculate while operation is still running!" (la partita e3 seme
  1181 della seconda run R5). L'attesa di 739d86a copriva solo alcuni punti. Correzione in `ProPlusAi` (nessuna classe di Hard toccata).
- File nuovi: `ai/proplus/SquadraGibilterra`, test `SquadraGibilterraTest` (12); autoplay `ConfrontoR6` + `ConfrontoR6Test` (4). Modificati:
  `ProPlusAi`, `ProPlusStrategaAi` (punto 0), `Impegno` (quota D, R6 negli acquisti e nel piazzamento, esclusione degli altri Alleati),
  `AlleatiR5` (R6, metodi resi visibili nel pacchetto, sostegno), `SbarcoCoordinato`, `Programmi`, `ProPlusTuning`, `RegistroDecisioni`
  (tipi, motivi, PRESA), `StrategaInterruttori`, `stratega-llm.json` (`impegno.r6`); autoplay `AutoplayOptions`, `AutoplayRunner`,
  `Riepilogo`, `RiepilogoGenerale` (etichetta quota), `ConfrontoCompleta`, `ConfrontoR5` (metodi visibili nel pacchetto), workflow
  `[completa]` (5 configurazioni x semi 1221-1260).
- Prove locali (Europa 1940, senza chiave): f1 seme 1221 12 round: costruzione R1-R4 (35, 35, 35, 60 PU; al R1 prima della correzione
  della soglia di guardia Hard prendeva 12 PU per Central United States), squadra completa e in guerra al R4 ⇒ partenza e arrivo al R4,
  sbarchi dallo snodo su Southern France (8 unita', R5) e Normandy Bordeaux (8 e 10), spola con scarico a Gibilterra. Visti e corretti
  prima del push: `PRESA` fuori elenco (vedi sopra), scorta della spola rimasta a Gibilterra (blocco a round alterni), trasporti vuoti
  della squadra fermi accanto al bersaglio, attaccanti della battaglia senza il bonus del porto all'acquisto.

- Test locali: AI di game-core 609 (1 saltato), `:ai:test` 13, `:proplus-autoplay:test` 46, `:game-headed:test` 94: 0 falliti (golden Hard,
  `NudoHardTest` con "Stratega senza chiave = Hard", `DiaryNeutralityTest`, `CampagnaOmbraTest` ombra accesa = spenta compresi).

#### Autoplay in CI (run 43264777394, commit a991cec, 200/200 partite [completa] senza chiave, semi 1221-1260, costo API 0)
Tentativo 1: `DiaryNeutralityTest` instabile (gia' noto) ⇒ rilancio dei job falliti; tentativo 2: 199 partite (il job a seme 1242 ha
perso il runner a meta' partita, nessun log); tentativo 3: rilanciato solo quel job, `autoplay-latest` ripubblicata con 200 partite.
**Errori del calcolatore ("Error while trying to set GameData" / "Can't calculate"): 0 in 200 partite** (R5: 12-13 su 80). Tutte
concluse: 198 con un vincitore, 2 stalli al tetto di 60 round (Hard vs Hard, semi 1226 e 1241).

| Configurazione | Asse / Alleati (stalli) | Quota del lato [IC 95%] | Confronto, p (Fisher) | Round vittoria mediana |
|---|---|---|---|---|
| a Hard / Hard | 15 / 23 (2) | Alleati 58% [42; 71] | - | 21 |
| f1 Hard / Alleati squadra | 16 / 24 | Alleati 60% [45; 74] | f1 contro a: 1,000 | 23 |
| e2 Asse impegno+assedio (70) / Hard | 25 / 15 | Asse 63% [47; 76] | - | 18 |
| f3 Asse assedio / Alleati squadra | 21 / 19 | Alleati 48% [33; 63] | f3 contro e2: 0,498 | 20 |
| g Asse assedio quota 80 / Hard | 30 / 10 | Asse 75% [60; 86] | g contro e2: 0,335 | 18 |

- Squadra: arrivata a Gibilterra al R4 in 75/80 partite (R3 3, R5 2), composizione tipica 1 portaerei + 1 caccia, incrociatore,
  cacciatorpediniere, sottomarino, 4 trasporti carichi (8 unita'); corazzata MAI comprata (147 PU spesi su ~165 nei R1-4: dopo i trasporti
  e le altre navi non restano 20 PU). Gibilterra alleata da R5 in tutte; battaglie navali della squadra ~0 (il mare 91/92 e' quasi sempre
  libero), sbarchi per prenderla 0,1-0,2 a partita.
- Sbarchi del programma: ~8,5 ondate a partita (6,9 unita' per ondata), Europa occidentale 48 e Italia/isole 12 unita' a partita (f1);
  totale alleato in Europa occidentale 129 contro 117 di Hard. Russia meglio (esercito R12 44 contro 32; Mosca cade 17/40 contro 20/40).
  Tedeschi in Europa occidentale R12 70 contro 64.
- **Costo**: trasporti USA persi 22,8 a partita (Hard 8,9), del programma 27,4 trasporti e 28,7 unita' perse in mare; spola 864 PU a
  partita, sostegno quasi mai (vittoria nemica sulla squadra < 1%). Il guadagno di sbarchi e' pagato dalle perdite della spola.
- Quota dell'Asse 80 contro 70: +5 vittorie (non distinguibile, p 0,34), reddito finale Asse 69 contro 60.

### Step R6b TRASPORTI PROTETTI — regola unica per i trasporti, scorta delle ondate, rientro, spola, pannello (2026-11-12)

Vedi "Trasporti protetti (step R6b)" e "Scelte di R6b". Motivo (80 partite di R6, run 43264777394): 30,5 trasporti del programma persi a
partita, quasi tutti vuoti nelle zone di sbarco del Mediterraneo; squadra ferma nella 91; vuoti mai rientrati (650 "gruppo fermo in 91"
in 40 partite f1); quota PU dal R5 al 60%.
- File nuovi: `ai/proplus/TrasportiProtetti`, test `TrasportiProtettiTest` (11); autoplay `ConfrontoR6b` + risorsa `r6-riferimento.json`.
  Modificati: `AlleatiR5`, `SbarcoCoordinato`, `SquadraGibilterra`, `Programmi`, `Impegno`, `RegistroDecisioni`, `Stratega`,
  `ProfiloStratega`, `stratega-llm.json` (`impegno.r6b`), `StrategistPanel` (game-headed); autoplay `Monitor` (`attacco_subito`),
  `ConfrontoCompleta`; workflow `[completa]` (semi 1261-1300).
- Test locali: game-core 3252 (1 saltato, 1 fallito: `ContentDownloaderIntegrationTest`, scarica da internet, bloccato dal proxy della
  sandbox, non toccato), `:ai:test` 13, `:game-headed:test` 94, `:proplus-autoplay:test` 46: verdi (golden Hard, `NudoHardTest` con
  "Stratega senza chiave = Hard", `DiaryNeutralityTest`, `CampagnaOmbraTest` compresi).
- Prove locali (Europa 1940, senza chiave, f1 seme 1261): prima prova 10 round, nessun errore, trovato e corretto il difetto della quota A3
  (scelta 1); seconda prova 14 round: 5 ondate (Southern France x2, Sardinia, Sicily, Normandy Bordeaux), 13 controlli SICURA, 2 RINUNCIA,
  1 ZONA_CAMBIATA (Normandy Bordeaux da 110), 8 rientri dei vuoti verso la 91 (6 arrivati), 1 rientro al porto; trasporti USA persi 0 fino
  al R13 (R14: 3 trasporti in 98, non del programma); spola 3 coppie a turno (42 PU su ~50 del programma: la quarta coppia non entra nei PU).

#### Autoplay in CI (run 43318646930, commit 8624c2e, tutto verde al 1° tentativo, 200/200 partite [completa] senza chiave, semi 1261-1300, costo API 0)
**Errori del calcolatore 0 in 200 partite**, 0 stalli, tutte con un vincitore. Righe "(R6)" = run 43264777394 (semi 1221-1260).

| Configurazione | Asse / Alleati | Quota del lato [IC 95%] | Confronto, p (Fisher) | R6 |
|---|---|---|---|---|
| a Hard / Hard | 17 / 23 | Alleati 58% [42; 71] | - | 15 / 23 (2 stalli) |
| f1 Hard / Alleati squadra (R6b) | 17 / 23 | Alleati 58% [42; 71] | f1 contro a: 1,000 | 16 / 24 |
| e2 Asse impegno+assedio / Hard | 18 / 22 | Asse 45% [31; 60] | - | 25 / 15 |
| f3 Asse assedio / Alleati squadra | 24 / 16 | Alleati 40% [26; 55] | f3 contro e2: 0,263 | 21 / 19 |
| g Asse assedio quota 80 / Hard | 24 / 16 | Asse 60% [45; 74] | g contro e2: 0,263 | 30 / 10 |

- **Trasporti** (f1, a partita, R6b / R6): comprati dal programma 56,3 / 53,5; trasporti USA persi (monitor) **9,3 / 22,8** (Hard vs
  Hard 5,0); trasporti del programma persi in mare **7,8 / 27,4**; rientrati a caricare 46,3 / 0. f3: persi 7,6 / 23,4, del programma
  6,6 / 33,7. Attacchi subiti: 3,8 a partita (f1), soprattutto 101 (sottomarini/flotta tedesca sul porto USA), 95, 93, 112; i trasporti
  persi negli attacchi sono quasi tutti VUOTI (7,7 vuoti contro 1,0 carichi a partita).
- **Ondate** (f1): 6,8 a partita (R6 8,9), 10,2 unita' per ondata (6,9), prese 257/270, tenute 1 round 143/257; controlli: sicure 3,8,
  scortate 1,6, zona cambiata 1,5, **rinunce 9,9 a partita** (f3 17,4); scorta per ondata 0,2 navi, 3,7 navi restano nella 91.
- **Porto**: truppe del programma ferme dopo il carico 1,1 per turno (R6 0,8), trasporti vuoti fermi al porto 1,4 (R6 3,6); quota PU del
  programma dal R5 68% (R6 60%).
- **Squadra** R4: portaerei, incrociatore, cacciatorpediniere, sottomarino, caccia, 3,8 trasporti (corazzata quasi mai); R5: + corazzata,
  2° caccia, 5,9 trasporti (C4 funziona). Navi da guerra perse quasi solo dal R13; turni senza navi nella 91 0,1-0,2 a partita.
- **Sbarchi alleati in Europa occidentale** a partita: f1 113 (programma 58 + Hard 55) contro a 106; Italia e isole 18,7 contro 26,2.
  Esercito russo R12 49,6 (a 39,0); Mosca cade 17/40 (a 21/40); Roma e Berlino 23/40 come in a.
- Giudizio: R6b fa quello che chiede (trasporti del programma persi −72%, rientri e spola funzionanti) ma il numero di vittorie non
  cambia (f1 = a). e2 18/40 contro 25/40 di R6 con codice dell'Asse identico: varianza tra run (p ~0,17), da tenere presente nei
  confronti tra run diverse.

### Step R6c ITALIA IN CONVOGLIO — spola italiana con stato corretto, regola A1 e convoglio scortato (2026-11-13)

Interruttore nuovo `italia_convoglio` (sopra `assedio`, solo Italia; default dal file dati `impegno.r6c.italia_convoglio_acceso_di_default` =
**false**: spento = Asse identico a prima; autoplay `--stratega-acceso Axis=impegno+assedio+italia_convoglio`; terza casella del pannello).
- **Causa del "prima della guerra"** della spola italiana (R6: 850 turni su 1980, 43%): senza una base dell'Asse in Africa
  `Programmi.puoScaricare()` era falso e la spola scriveva il testo di default degli USA. Ora (`ConvoglioItalia.meta`): base = la base
  dell'Asse in Africa piu' vicina via mare dal porto (`basi_africa_italia`); senza base, sbarco sul bersaglio africano di valore piu' alto con
  vittoria >= 70 (`soglia_sbarco`), da una zona confinante; mai "prima della guerra", mai il Regno Unito come base.
- **E2 regola A1 per l'Italia**: `TrasportiProtetti.valuta` con difensori = navi da guerra italiane e tedesche della zona, aerei
  italiani/tedeschi che possono fare scramble, aerei sulle portaerei; gli aerei tedeschi non vengono mossi.
- **E3 convoglio**: i trasporti partono con la scorta minima (una nave da guerra italiana alla volta, quella che abbassa di piu' la vittoria
  nemica, da qualsiasi zona da cui raggiunge l'arrivo) fino alla zona piu' lontana sicura; scorta ferma con i trasporti, rientro insieme.
- **E4 acquisti**: prima navi da guerra (`tipi_flotta_italia`, un'unita' alla volta con il calo maggiore per PU, max 4) finche' la zona d'arrivo
  e' sicura con tutta la flotta; poi coppie complete (trasporto + carico); truppe in attesa contate in unita'.
- Registro: tipo `italia_convoglio` (round, stato, base, sicurezza della rotta, acquisto, caricate/scaricate); `trasporti_sicurezza` e
  `attacco_subito` anche per le navi italiane. Sezione "R6c" (o "R6b-bis" con semi >= 1301) del riepilogo (`ConfrontoItalia`).
- Test: `ConvoglioItaliaTest` (7), autoplay `ConfrontoItaliaTest` (2). Suite locale: 3414 test, 1 fallito (`ContentDownloaderIntegrationTest`,
  rete della sandbox), 1 saltato; golden Hard, `NudoHardTest`, `DiaryNeutralityTest`, `CampagnaOmbraTest` verdi.
- Run `[completa]`: e2 (Asse impegno+assedio quota 70 vs Hard) e h (e2 + italia_convoglio vs Hard), semi 1261-1300, 80 partite.

#### Autoplay in CI (run 43340700205, commit 7f7943d, tutto verde al 1° tentativo, 80/80 partite [completa] senza chiave, semi 1261-1300, costo API 0)
**Errori del calcolatore 0**, 0 stalli, tutte con un vincitore.

| Configurazione | Asse / Alleati | Quota Asse [IC 95%] | p (Fisher) | Round vittoria mediana |
|---|---|---|---|---|
| e2 Asse impegno+assedio / Hard | 20 / 20 | 50% [35; 65] | - | 19 |
| h e2 + italia_convoglio / Hard | **30 / 10** | **75% [60; 86]** | **0,037 contro e2** | 17 |

- Italia (h contro e2, a partita): unita' portate in Africa via mare 0,7 contro 1,4 (quasi nulla in entrambe); rotta sicura in 221 turni
  su 416 di acquisto del convoglio; convogli fermi 0,8; truppe ferme al porto dopo il carico **3,9 per turno**; acquisti della quota 3,9
  fanterie + 3,1 artiglierie + 2,6 trasporti + 5,1 cacciatorpediniere + 1,7 incrociatori (e2: 1,3 + 0,4 + 0,9 + 8,4 + 0,3); trasporti
  persi 4,5 contro 3,5.
- Africa e Italia: territori africani dell'Asse R8 4,8 contro 3,1, R16 3,8 contro 1,9; Egitto dell'Asse a R8 18/39 contro 7/40; reddito
  italiano R12 18,0 contro 12,1 (bonus 4,7 contro 2,6); **Roma cade 13/40 contro 26/40**.
- Lettura (non verificata con un esperimento): il convoglio quasi non parte (A1 per l'Italia: bombardieri e caccia britannici coprono il
  Mediterraneo), quindi il guadagno NON viene dalle unita' portate in Africa ma probabilmente dagli acquisti: fanteria e artiglieria in
  attesa al porto (Northern Italy) difendono l'Italia (Roma cade la meta' delle volte) e la flotta comprata prima tiene le zone vicine.
  Da confermare con R6b-bis (semi 1301-1340).

### Step R6b-bis — stessa versione di R6c, semi nuovi, anche contro gli Alleati con la squadra (2026-11-13)
Nessun cambio di codice: solo il workflow `[completa]` = 4 configurazioni x semi 1301-1340 = 160 partite senza chiave: e2' (Asse
impegno+assedio vs Hard), h' (e2' + italia_convoglio vs Hard), f3' (Asse di e2 vs Alleati impegno+squadra_gibilterra), i (Asse di h vs
Alleati di f3). Sottosezione "R6b-bis" (`ConfrontoItalia`, semi >= 1301) + "R6b" (Alleati). Somma h+h' contro e2+e2' (80 per lato) nel report.

#### Autoplay in CI (run 43349893920, commit af313a3, tutto verde al 1° tentativo, 160/160 partite [completa] senza chiave, semi 1301-1340, costo API 0)
**Errori del calcolatore 0**, 0 stalli.

| Configurazione | Asse / Alleati | Quota Asse [IC 95%] | p (Fisher, convoglio contro senza) |
|---|---|---|---|
| e2' Asse impegno+assedio / Hard | 26 / 14 | 65% [50; 78] | - |
| h' e2' + italia_convoglio / Hard | 26 / 14 | 65% [50; 78] | 1,000 |
| f3' Asse di e2 / Alleati squadra | 26 / 14 | 65% [50; 78] | - |
| i Asse di h / Alleati squadra | 24 / 16 | 60% [45; 74] | 0,818 |

- **Somma con R6c** (stessa versione): h+h' 56/80 (70%) contro e2+e2' 46/80 (57,5%), Fisher **p 0,139**: il +25 punti di R6c (p 0,037) non
  si ripete. e2 nelle quattro run con lo stesso codice dell'Asse: 25, 18, 20, 26 su 40 (89/160 = 56%); contro questo h+h' p 0,036, ma e'
  un confronto tra run diverse (varianza tra run gia' vista). Verdetto: convoglio non distinguibile da senza, al massimo un effetto piccolo.
- Convoglio (h'): unita' in Africa via mare 1,1 contro 2,4 (meno di senza), rotta sicura 216/431 turni, truppe ferme al porto 3,6 per
  turno, Roma cade 15/40 come e2' (15/40): il meccanismo ipotizzato in R6c (truppe al porto che difendono l'Italia) non si vede qui.
- Squadra degli Alleati contro l'Asse con assedio: Alleati 14/40 come contro Hard (f3' = e2'): `squadra_gibilterra` non aiuta gli Alleati.

### Step P1 COMPITO — impianto "compito" applicato agli USA (2026-11-17)

Vedi "Compiti (step P1)" e "Scelte di P1". Motivo (40 partite f3 di R6b-bis): dal R5 gli USA compravano solo trasporti e truppe, zero navi
da guerra (lo sguardo dell'acquisto era la sola zona 91), 703 rinunce della regola dei trasporti senza risposta, 44 trasporti a R18 (41
inattivi), ~80 unita' ferme: tre regole separate (acquisto, sicurezza, scorta) che non conoscevano l'obiettivo.
- File nuovi: `ai/proplus/Compiti`, `Compito`, `Ostacolo`, `Risposta`, risorsa `proplus/strategia/compiti.json`, test `CompitiTest` (13);
  autoplay `MonitorP1`, `ConfrontoP1`, test `ConfrontoP1Test` (2). Modificati: `StrategaInterruttori` (`compiti`), `Impegno.attivo`,
  `ProPlusAi` (acquisto, `playTask`), `ProPlusTuning` (ordini, tetto, trasporti, carico anfibio), `RegistroDecisioni` (tipi e motivi),
  `Stratega.registra`, `ProfiloStratega`, `StrategistPanel` (casella "Compiti (USA)"); autoplay `Monitor`, `Riepilogo` (blocco `p1`),
  `ConfrontoCompleta` (sezione "P1"); workflow `[completa]` = a, p2, e2, p1 x semi 1341-1380 (160 partite, costo API 0).
- Test locali: game-core 3272 (1 fallito: `ContentDownloaderIntegrationTest`, rete della sandbox, non toccato; 1 saltato), AI di game-core
  640 verdi (golden Hard, `NudoHardTest` "Stratega senza chiave = Hard", `DiaryNeutralityTest`, `CampagnaOmbraTest`), `:ai:test` 13,
  `:game-headed:test` 94, `:proplus-autoplay:test` 50: verdi. JDK 25 non presente nella sandbox: scaricato Temurin 25.0.1 da GitHub.
- Prove locali (Europa 1940, senza chiave), registro letto turno per turno, difetti corretti prima del push: (1) MARE saturato al 100% =
  nessun acquisto (R1-R2) ⇒ acquisto a blocco; (2) flotta avanti da sola e trasporti carichi fermi al porto ⇒ convoglio; (3) senza sosta
  sicura la flotta lasciava il trasporto carico al porto ⇒ insieme nella zona meno esposta; (4) "6-7 trasporti comprati" a turno ma 1
  posseduto: il divieto a Hard toglieva i trasporti anche agli ordini del compito ⇒ divieto solo senza trasporti del compito; (5) France
  senza testa di ponte (DISTANZA 60) preferita alle teste di ponte ⇒ capitale interna bersaglio solo con testa di ponte; (6) flotta nemica
  battibile nella zona non registrata come MARE ⇒ ostacolo nominale. Prova finale p1 seme 1341 (14 round): R1 al R6 (flotta in 91 al R5),
  FRANCIA (119 contro 147 PU), sbarchi del compito su Holland Belgium R6 (2 unita'), R8 (12), R11 (18), France attaccata via terra e
  liberata al R12 (ripresa dalla Germania al R13), poi Southern France con acquisto MARE (2 corazzate + 1 cacciatorpediniere, vittoria nemica
  100% → 46%); turni MARE 6/6 con risposta (4 con acquisto o attacco); 0 trasporti USA persi; R12: 17 trasporti (9 inattivi), 18 unita' in
  patria. Prova p2 seme 1342 (10 round, Asse Hard): R1 al R5, FRANCIA (115 contro 165), battaglia navale in 89 contro un sottomarino (si e'
  immerso: "non vinta", 0 perdite), sbarchi su Holland Belgium R6/R8/R10, 0 trasporti persi.

#### Autoplay in CI (run 44178195628, commit c7366b1, tutto verde al 1° tentativo, 160/160 partite [completa] senza chiave, semi 1341-1380, costo API 0)
**Errori del calcolatore 0**, 0 stalli, tutte con un vincitore. Numeri ricontabili dal blocco `p1` dei `riepilogo.json` (campi tra parentesi).

| Configurazione | Asse / Alleati | Quota Alleati [IC 95% Wilson] | p (Fisher) | Round vittoria mediana |
|---|---|---|---|---|
| a Hard / Hard | 20 / 20 | 50% [35; 65] | - | 22 |
| p2 Hard / Alleati compiti | 22 / 18 | 45% [31; 60] | p2 contro a 0,823 | 21 |
| e2 Asse impegno+assedio / Hard | 22 / 18 | 45% [31; 60] | - | 18 |
| p1 Asse impegno+assedio / Alleati compiti | **35 / 5** | **12,5% [5; 26]** | **p1 contro e2 0,003 (peggio)** | 16 |

Criteri (p1 / p2; tra parentesi gli USA di Hard sugli stessi semi, e2 / a):
1. R1 entro R6 (`r1_round`): 40/40 / 40/40 — si'. Direzione (`direzione`): FRANCIA 34 e 37, ITALIA 6 e 3.
2. Turni MARE senza risposta (`turni_mare_senza_risposta`): 0 su 149 / 0 su 135 — si' (con acquisto o attacco, criterio piu' severo:
   97/149 e 89/135; gli altri hanno solo SCORTA).
3. Navi da guerra + aerei comprati dagli USA dal R5 a round (`acquisti_usa_dal_r5`): 2,44 / 2,22 (Hard 1,84 / 1,84; solo navi 0,90 /
   0,55 contro 0,84 / 0,74); trasporti inattivi R12 (`per_round.12.trasporti_inattivi`) 8,9 / 8,0 (Hard 24,4 / 23,1) — si'. Ma trasporti
   comprati dal R5 29,5 / 39,5 (Hard 31,9 / 38,1): il conteggio "inattivi" e' solo dei trasporti vuoti fermi; quelli carichi fermi non contano.
4. Primo sbarco verso la capitale entro R8 (`primo_sbarco_capitale_round`) 35/40 / 38/40; Southern Italy o France attaccate dagli USA
   (`attacchi_usa`) 32/40 / 38/40 (Hard 30/40 / 33/40) — si'.
5. Unita' USA ferme patria + base a R12 (`per_round.12.ferme_patria_base`) 9,4 / 13,5 (Hard 22,5 / 24,5) — si', **ma le truppe sono
   passate in mare**: unita' USA a bordo (`regioni_usa.mare`) R8 12,3 / 12,3, R12 16,7 / 21,2, R16 31,7 / 40,3 (Hard 0,7-3,8).
6. Trasporti USA persi a partita (`trasporti_usa_persi.totale`) 1,4 / 0,8 (Hard 5,1 / 6,3) — si'.
7. 0 errori del calcolatore, 0 stalli, 160/160 con un vincitore — si'.
- **Effetto sul gioco (p1 contro e2)**: Roma cade 9/40 contro 22/40, Berlino 5/40 contro 18/40, Mosca 35/40 contro 25/40; reddito
  italiano R12 20 contro 15. Sbarchi USA (monitor, unita' a partita): Holland Belgium 31,9, Gibilterra 4,5, Normandy 3,6, Italia 1,8;
  con Hard Western Germany 13,9, Holland 6,5, Normandy 5,1, Southern Italy 3,9, Mediterraneo/Nord Africa 3,5-8,3 a terra. Il compito porta
  tutti gli USA sulla direzione FRANCIA, li tiene sui trasporti in attesa di uno sbarco "ottenibile" e toglie al Mediterraneo la pressione
  che Hard gli dava: l'Italia non e' piu' attaccata e l'Asse con l'assedio vince prima (R16 contro R18). Contro l'Asse di Hard (p2) nessuna
  differenza.

### Step P2 LIVELLO ALLEANZA — direzione scelta dall'alleanza, testa di ponte condivisa, compito del Regno Unito (2026-11-18)

Vedi "Livello alleanza (step P2)" e "Scelte di P2". Motivo (run P1 44178195628): direzione scelta sulla sola facilita' (FRANCIA 34/40),
USA fuori dal Mediterraneo, tutta la forza USA sequestrata dal compito, sbarco solo se "ottenibile" con le sole forze USA (truppe ferme a
bordo), Regno Unito Hard senza compito; p1 5/40 contro e2 18/40 (p 0,003).
- File nuovi: `ai/proplus/Alleanza`, `ValoreDirezione`; autoplay `MonitorP2`, `ConfrontoP2`, test `ConfrontoP2Test`. Modificati:
  `Compiti` (squadra combinata, `forzaOra`, risultati continui, `Cassa`, rilascio a Hard, rinforzo, limite a bordo, presa via terra, AA
  escluse dallo sbarco), `Compito`, `Risposta`, `RegistroDecisioni`, `compiti.json` v2, `StrategistPanel` (casella "Compiti (USA + Regno
  Unito)"), commenti `Stratega`/`ProfiloStratega`; autoplay `Monitor`, `Riepilogo` (blocco `p2`), `ConfrontoCompleta` (sezione "P2");
  workflow `[completa]` = a, p2, e2, p1 x semi 1381-1420 (160 partite, costo API 0); test `CompitiTest` (20).
- Test locali: game-core 3279 (2 falliti: `ContentDownloaderIntegrationTest`, rete della sandbox; `DiaryNeutralityTest` solo nel giro
  completo con 2 partite in parallelo sulla stessa CPU, verde da solo 2 volte su 2), `:ai:test`, `:game-headed:test`,
  `:proplus-autoplay:test` verdi. JDK 25 scaricato da GitHub (Temurin 25.0.1); Maven Central a tratti 429 (ritentato).
- Prove locali (Europa 1940, 14-16 round, 7 partite), difetti trovati nel registro e corretti prima del push: (1) al R1 gli USA neutrali
  vedevano valore 0 e ostacoli infiniti; (2) con il punto di vista britannico e i dati AI americani il calcolatore riceveva unita'
  britanniche tra attaccanti e difensori (eccezione) ⇒ i conti dell'alleanza li fa la prima nazione in guerra; (3) Berlino "testa di
  ponte" della FRANCIA ⇒ capitali successive escluse; (4) Il Cairo perso e ripreso contava come testa di ponte ⇒ solo territori nemici al
  primo controllo; (5) presa via terra eseguita come sbarco ("nessun carico"); (6) sbarco britannico rifiutato dal motore per un cannone
  contraereo a bordo; (7) CAPACITA: troppi trasporti con la regola P1, troppo pochi con il tetto alle truppe mancanti ⇒ 32 posti.
  Prova finale p1 seme 1381 (16 round): FRANCIA R1-R3, poi MEDITERRANEO; USA in Mediterraneo/Nord Africa 16 / 28 / 23 unita' a R8 /
  R12 / R16; sbarchi del compito Morocco R6 (16 unita'), Sicilia, Sardegna, Southern Italy; Roma cade al R12; Egypt dell'Asse 8/16 round;
  a bordo 14 / 0 / 1; 0 trasporti USA persi; nel R13-15 Hard con le unita' USA rilasciate sbarca su neutrali (Spain, Turkey, Sud
  America). Seme 1383: MED 10 / FR 6 round, Egypt dell'Asse 13/16, Roma non cade, a bordo R16 16. p2 seme 1382 (versione precedente
  della CAPACITA): MED 9 / FR 7, sbarco congiunto su Denmark al R11 (USA + 1 britannica, perso al round dopo), 8 trasporti USA persi.

#### Autoplay in CI (run 44353323969, commit ad31c69, tutto verde al 1° tentativo, 160/160 partite [completa] senza chiave, semi 1381-1420, costo API 0)
**Step FALLITO**: p1 1/40 vittorie alleate contro e2 16/40 (Fisher p < 0,001); p2 6/40 contro a 20/40 (p 0,002). Peggio di P1 (5/40, 18/40).
0 errori del calcolatore (log), 0 stalli, 160/160 con un vincitore. Numeri dai blocchi `p2`/`esito` dei `riepilogo.json`.

| Configurazione | Asse / Alleati | Quota Alleati [IC 95% Wilson] | p (Fisher) | Round vittoria mediana |
|---|---|---|---|---|
| a Hard / Hard | 20 / 20 | 50% [35; 65] | - | 22 |
| p2 Hard / Alleati compiti | 34 / 6 | 15% [7; 29] | 0,002 contro a | 17 |
| e2 Asse impegno+assedio / Hard | 24 / 16 | 40% [26; 55] | - | 18 |
| p1 Asse impegno+assedio / Alleati compiti | 39 / 1 | 3% [0; 13] | < 0,001 contro e2 | 15 |

Criteri (p1 / e2): 1 round con Egypt dell'Asse (`round_egitto_asse`) 8,4 (53% dei round) / 8,0 (39%): NO. 2 Roma cade (`cadute.roma`) 10/40 / 17/40: NO;
reddito italiano R12 / R16 (`per_round.N.reddito_italia`) 20,9 / 15,1 contro 16,3 / 11,4: NO. 3 Mosca cade (`cadute.mosca`) 39/40 / 28/40: NO.
4 vittorie: FALLITO (sopra). 5 direzione prevalente (`direzione_prevalente`) p1 MED 30 / FR 10, p2 MED 27 / FR 13; round MED/FR (`round_per_direzione`)
p1 10,0 / 5,8, p2 11,0 / 8,3; decisioni (`decisioni_condivise`) p1 ACCUMULO 246, CONGIUNTO 136, NIENTE 45, LOGORAMENTO 15. 6 con FRANCIA: sbarchi USA con
britannici a fine round (`sbarchi_usa_con_francia*`) p1 24/49 = 49% (criterio 50%: NO), p2 34/77 = 44%; congiunti tenuti il round dopo
(`sbarchi_congiunti_con_francia*`) p1 10/24 = 42% (criterio 60%: NO), p2 21/34 = 62%. 7 a bordo USA+UK R12 (`per_round.12.a_bordo_totale`) p1 5,9 (si'),
p2 7,1; trasporti UK inattivi R12 p1 2,1 (si'). 8 trasporti USA persi (`trasporti_usa_persi`) p1 0,9 / e2 5,1 (si'), 0 errori, 0 stalli (si').
- Sbarchi veri degli Alleati a partita: p1 13 contro e2 45, p2 15 contro a 51; reddito finale Alleati p2 84 contro 122 (IC Welch esclude lo 0);
  trasporti britannici a R12 p1 2,4 contro 12,2 di Hard. Berlino cade 1/40 (e2 18/40).
- Causa probabile (dal codice, NON verificata con un esperimento): in `Compiti.Turno.ordina` il divieto dei trasporti a Hard (`KEY_TRASPORTI`) vale per
  OGNI nazione del compito in ogni turno in cui il compito non ne compra; con P2 vale anche per il Regno Unito, che con MEDITERRANEO ha solo U1 ⇒ Hard
  britannico non compra piu' trasporti e non sbarca piu' in Europa. Gli USA rilasciano a Hard solo cio' che il compito non usa, ma gli sbarchi di Hard
  americani crollano comunque (201 contro 876 sbarchi USA tra tutte le partite).

### Step P2-bis — prova di chiusura: via il divieto dei trasporti a Hard (2026-11-18)

Scopo: separare la causa del fallimento di P2. Se senza divieto gli Alleati con `compiti` tornano al livello di Hard, la linea "compiti"
resta aperta; altrimenti si chiude (criteri e regola d'arresto decisi prima, nel prompt). Nient'altro cambia: direzione, risultato
condiviso, compito del Regno Unito, quote, soglie e parametri come in P2. ProAi (Hard) e interruttori spenti invariati.
- **Tolto**: (1) il divieto a Hard di comprare trasporti per le nazioni del compito (`Compiti.KEY_TRASPORTI`, `vietaTrasporti`, la
  scrittura in `Turno.ordina`, il ramo in `ProPlusTuning.buysSeaTransports`): via del tutto, non condizionale. (2) Altri limiti trovati
  alla capacita' di sbarco di Hard, tutti del livello alleanza (uso SBARCO): `Compiti.usate` sequestrava al combattimento di Hard TUTTI i
  trasporti della nazione (anche vuoti e lontani) e tutte le truppe trasportabili nelle fabbriche delle truppe ⇒ ora solo i trasporti
  carichi e il loro carico; `nonCombattimento` tratteneva tutti i trasporti ⇒ solo i carichi; `muoviTrasporti` riportava al porto i
  trasporti vuoti (consumandone il movimento) ⇒ i vuoti sono di Hard; le truppe pronte trattenute al porto fino ai posti liberi di tutti
  i trasporti posseduti ⇒ di Hard. Il ramo P1 (alleanza senza `direzioni`) non e' toccato: con `compiti.json` v2 non e' usato.
  Il compito continua a comprare i propri trasporti con la regola CAPACITA (che conta anche i trasporti posseduti, quelli di Hard compresi).
- **Registro** (solo lettura, nessuna decisione lo usa): `Compiti.KEY_SCARICATE` = id delle unita' scaricate dal compito nel turno (il
  compito muove prima di Hard: differenza dei `getUnloaded` prima/dopo la sua parte di combattimento e non combattimento). Monitor:
  `sbarchi[].unita_compito`, `round[].p2.trasporti_piazzati` (USA, Regno Unito). Blocco `p2.p2bis` del `riepilogo.json`:
  `trasporti_comprati.N.compito/hard/totale` (compito = trasporti nei suoi ordini `compito_acquisto`, al massimo quelli piazzati nel round;
  Hard = il resto dei piazzati), `unita_sbarcate.N.compito/hard/totale`, `trasporti_posseduti.N.4/8/12` (N = Americans, British).
  Tabella "P2-bis" nella sezione "P2" di `riepilogo-generale.md`.
- Test: `CompitiTest` 22 (nuovi: con `compiti` acceso Hard puo' comprare trasporti per USA e Regno Unito; con SBARCO trattenuti solo i
  trasporti carichi e il carico, non i vuoti ne' le truppe in patria; il vecchio "Hard non compra" ora verifica il contrario),
  `ConfrontoP2Test` 2. Suite: AI di game-core 649 (1 saltato; golden Hard, `NudoHardTest`, `DiaryNeutralityTest`, `CampagnaOmbraTest`,
  `CompitiTest`), `:ai:test` 13, `:proplus-autoplay:test` 52, `:game-headed:test` 94: verdi. JDK 25 Temurin 25.0.1 da GitHub; Maven
  Central 429 al primo tentativo (ritentato).
- **Prova locale** p1 seme 1421, 12 round (464 s, nessuna vittoria entro 12, VC Asse 6 / Alleati 5, 0 eccezioni): trasporti posseduti
  R4 / R8 / R12 USA 1 / 16 / 24, Regno Unito 6 / 10 / 10 (P2 in CI: UK R12 2,4); trasporti comprati USA 35 (compito 0, Hard 35), UK 12
  (compito 0, Hard 12); unita' sbarcate USA 72 (compito 28, Hard 44), UK 56 (tutte di Hard) = 128 (P2 in CI: 57 a partita); direzione
  MED 6 / FR 6 round; Egypt dell'Asse 6/12 round; Roma cade al R10. Il compito non ha comprato trasporti in nessun turno (CAPACITA: i
  posseduti, quelli di Hard compresi, bastano): con il divieto tolto tutti i trasporti nuovi sono di Hard.
- CI: `[completa]` = e2, p1 x semi 1421-1460 (80 partite, costo API 0). Primo push `[completa]` (240227e) solo `.md` ⇒ ignorato
  (`paths-ignore`): la run e' partita dal commit 27df0b4 (tocca anche il workflow).

#### Autoplay in CI (run 44390108394, commit 27df0b4, tutto verde al 1° tentativo, 80/80 partite [completa] senza chiave, semi 1421-1460, costo API 0)
**Linea "compiti" per gli Alleati APERTA** (criterio 3: p1 15/40 >= e2 12/40 − 4; Fisher p 0,64). 0 errori del calcolatore (log), 0 stalli,
80/80 con un vincitore. Numeri dai `riepilogo.json` (campi tra parentesi; medie per partita, R12 sulle partite arrivate al R12: e2 34, p1 37).

| Configurazione | Asse / Alleati | Quota Alleati [IC 95% Wilson] | Round vittoria mediana |
|---|---|---|---|
| e2 Asse impegno+assedio / Hard | 28 / 12 | 30% [18; 45] | 17 |
| p1 Asse impegno+assedio / Alleati compiti | 25 / 15 | 38% [24; 53] | 18 |

1. Trasporti posseduti R4 / R8 / R12 (`p2.p2bis.trasporti_posseduti`): p1 UK 5,5 / 8,8 / **9,7** (>= 8: si'; P2 2,4), USA 1,1 / 15,9 /
   **21,9** (>= 20: si'; P2 12); e2 UK 6,7 / 9,7 / 11,5, USA 1,0 / 19,9 / 26,7.
2. Unita' sbarcate a partita USA + UK (`p2.p2bis.unita_sbarcate.N.totale`): p1 **168,7** contro e2 126,6 = 133% (>= 80%: si'; P2 57 contro
   176). p1: USA 104,5 (compito 51,7, Hard 52,8), UK 64,3 (compito 2,7, Hard 61,6); e2 USA 69,2, UK 57,4.
   Trasporti comprati (`trasporti_comprati`): p1 USA compito 4,9 / Hard 31,6, UK compito 0,5 / Hard 15,1; e2 USA 33,9, UK 15,5.
3. Vittorie alleate: p1 15/40 contro e2 12/40 (+3; Fisher 0,64): APERTA. Attenzione: e2 (stesso codice dell'Asse e degli Alleati di
   Hard) era 16/40 in P2, 18/40 in P1: anche qui varianza tra run; il confronto valido e' dentro la run.
4. Egypt dell'Asse (`p2.round_egitto_asse`/`round_con_fotografia`): p1 8,4 / 19,6 (43% dei round), e2 7,8 / 17,2 (45%). Cadute
   (`p2.cadute`): Southern Italy p1 22/40 contro e2 14/40, Germany 15 contro 12, Russia 30 contro 31. Reddito italiano R12
   (`p2.per_round.12.reddito_italia`) 18,4 contro 18,3. Esercito R12 (`round[12].r4.esercito`): tedesco 119,7 contro 123,8, russo 25,8
   contro 23,7. Direzione prevalente (`p2.direzione_prevalente`) p1 MEDITERRANEO 25, FRANCIA 15.
- Lettura: tolti divieto e sequestri, gli Alleati con `compiti` tornano al livello di Hard (anzi sopra, non distinguibile) e sbarcano piu'
  di Hard; il crollo di P2 veniva dal divieto e dai sequestri, non dal livello alleanza in se'. Il compito del Regno Unito quasi non
  sbarca (2,7 unita' a partita): gli sbarchi britannici sono di Hard. Nessun guadagno misurabile del compito sopra Hard (+3 vittorie, p 0,64).

### Step P3 — Regno Unito: Il Cairo tenuto e ponte come peso sui bersagli di Hard (2026-11-18)

Vedi "Citta' da tenere e peso del ponte (step P3)" e "Scelte di P3". Motivo (run P2-bis 44390108394): il compito britannico non
agiva (U1 "nessuna fabbrica accanto: PU a Hard" in 440 turni su 783; Egypt dell'Asse a fine R1 31/40) e U2 sbarcava 2,7 unita' a
partita su un bersaglio suo. Regola: niente divieti, tetti o sequestri sulle forze di Hard oltre B1 (riserva minima) e B4 (PU solo
quanto serve).
- File nuovi: `ai/proplus/CittaPonte`, test `CittaPonteTest` (12); autoplay `ConfrontoP3`, test `ConfrontoP3Test` (2).
  Modificati: `StrategaInterruttori` (`regno_unito_p3`), `Compiti` (fotografia del round, U1/U2 sostituiti, agganci acquisto /
  combattimento / non combattimento, `trattenute` + riservate), `ProPlusTuning` (`attackPriorityPlanBonus`, `stagingOrders`),
  `ProPlusAi` (registro dopo il non combattimento di Hard), `RegistroDecisioni` (`ponte_peso`, `cairo_tenuta`, codici PERSO /
  NESSUNA_TESTA / PESO_SEGUITO / PESO_IGNORATO), `Stratega`, `ProfiloStratega`, `StrategistPanel` (casella), `compiti.json`
  (blocco `p3`); autoplay `MonitorP2` (`uk_egitto`), `Riepilogo` (blocco `p3`), `ConfrontoCompleta` (sezione "P3"); workflow
  `[completa]` = e2, p1, p3 x semi 1461-1500 (120 partite, costo API 0).
- Test locali: AI di game-core 661 (1 saltato; golden Hard, `NudoHardTest`, `DiaryNeutralityTest`, `CampagnaOmbraTest`,
  `CompitiTest` 22, `CittaPonteTest` 12), `:ai:test` 13, `:proplus-autoplay:test` 54, `:game-headed:test` 94: verdi. JDK 25
  Temurin 25.0.1 da GitHub.
- Prove locali p3 seme 1461, 12 round (le simulazioni dell'AI restano casuali: stesso seme, partite diverse), registro letto
  turno per turno. Prova 1 (prima delle correzioni): R1 Egypt minacciato (41%), 5 unita' riservate (2 fanterie, artiglieria,
  meccanizzata, il corazzato di Alexandria), dopo le leve 9%, l'Italia attacca ma non lo prende; R2 "tenuto" al 9% ma a fine
  turno 80% (Hard aveva tolto unita' da Egypt e svuotato i vicini) ⇒ preso dall'Italia; R3 ripreso via mare con 3 trasporti
  (Persia orientale, Somalia italiana, Kenya: 5 unita', vittoria 85%); R4 tenuto. Egypt dell'Asse 1 round su 12. Teste di ponte:
  contavano i neutrali presi dagli USA (Venezuela, Colombia...) ⇒ corretto. Prova 2 (correzioni 8 e 9): R1 minacciato 49% →
  18% con la riserva, tenuto; R2 tenuto; R3 33% all'acquisto, 83% a fine turno ⇒ perso (causa: gli aerei in Egypt non erano
  tenuti fermi ⇒ corretto, scelta 8); R4-R5 persi (ripresa 44% e 56% < 70: 13 + 6 PU, 4 fanterie e 1 trasporto in Sudafrica,
  consegna via mare partita al R5); R6 ripreso (99%, 4 via terra + 1 via mare); R7-R12 tenuto. Egypt dell'Asse 3 round su 12.
  Sbarchi USA 18, con britannici a fine round 1; britannici mandati da Hard sulle teste di ponte 15 (6 via mare), quasi tutti
  su Spagna/Portogallo. Trasporti UK R12 9, United Kingdom mai perso. 0 eccezioni.
  Prova 3 (con la correzione degli aerei, commit 7c7014b): R1 minacciato 45% → 7%, tenuto (6 britannici a fine R1); R2
  tenuto; R3 7% all'acquisto, riserva al limite (39%), 97% a fine turno ⇒ perso (Hard ha mosso le unita' libere) ⇒ scelta 9
  (margine: riserva fino al 20%); R4 ripreso (100%: 3 via terra, 8 via mare da Somalia britannica e altre coste); R5-R12
  tenuto. Egypt dell'Asse 1 round su 12. Ponte: Normandy Bordeaux attaccata dagli USA al R6 (Hard britannico ci attacca, 4
  unita'), presa al R7 (Hard ci manda 12 unita' via mare), R11 9, R12 4; sbarchi USA 7, con britannici a fine round 4 (57%),
  3 su 3 ancora alleati il round dopo; britanniche sulle teste di ponte 35 (27 via mare). Trasporti UK R12 12. La CI gira con
  la riserva al 20% (commit successivo a 7c7014b; la run di 7c7014b e' annullata dal push nuovo).
- CI: `[completa]` = e2, p1, p3 x semi 1461-1500.

#### Autoplay in CI (run 44415347045, commit 3103101, 119/120 partite [completa] senza chiave, semi 1461-1500, costo API 0)
**Step FALLITO** per il criterio 4: p3 7/40 vittorie alleate contro e2 13/40 (-6, soglia -5; Fisher p 0,20, con e2 su 39 partite
valide p 0,13: non e' una conclusione statistica, ma la regola decisa prima e' "-5 o piu' = fallito"). Criterio 1 RAGGIUNTO.
1 partita fallita: e2 seme 1464 al R3, "Can't calculate while operation is still running!" (calcolatore; Asse Stratega contro
Alleati Hard: P3 non attivo). 0 stalli nelle 119 complete. Release `proplus-latest` e `autoplay-latest` su 3103101.
Numeri dal blocco `p3` (e `p2`) dei `riepilogo.json` (campi tra parentesi).

| Configurazione | Asse / Alleati | Quota Alleati [IC 95% Wilson] | Fisher |
|---|---|---|---|
| e2 Asse impegno+assedio / Hard | 26 / 13 (+1 errore) | 33% [20; 48] | - |
| p1 Asse / Alleati compiti | 32 / 8 | 20% [10; 35] | contro e2 0,31 |
| p3 Asse / Alleati compiti + regno_unito_p3 | 33 / 7 | 18% [9; 32] | contro e2 0,20; contro p1 1,00 |

1. Egypt dell'Asse a fine R1 / R2 / R3 / R4 (`egitto_asse_fine_round`): p3 **11** / 17 / 24 / 22 su 40 (criterio <= 15 a R1: SI');
   p1 28 / 32 / 34 / 32, e2 28 / 33 / 36 / 31. Quota dei round (`round_egitto_asse`/`round_con_fotografia`): p3 **27%**, e2 43%,
   p1 50% (criterio >= 10 punti sotto e2: SI', -16). Britannici in Egypt a fine R1 (`uk_in_egitto_r1`): 4,2 / 0,7 / 1,1.
2. Sbarchi USA con britannici a fine round (`sbarchi_alleati_con_britannici`/`sbarchi_alleati`): p3 133/703 = **19%** (criterio
   50%: NO), p1 15%, e2 12%; di questi ancora alleati un round dopo (`..._ancora_alleati`/`..._noti_round_dopo`): p3 87/128 =
   **68%** (criterio 70%: NO), p1 68%, e2 84%. Britanniche mandate da Hard sulle teste di ponte (`uk_mandate_teste_di_ponte`):
   45,8 a partita (26,0 via mare).
3. Unita' sbarcate USA+UK (`unita_sbarcate_usa_uk`): p3 158,6 contro p1 145,3 = 109% (>= 90%: SI'), e2 135,9; trasporti UK R12
   (`trasporti_uk_r12`) 10,9 (>= 8: SI'), p1 8,5, e2 11,5; United Kingdom perso (`regno_unito_perso`) p3 0, e2 0, p1 1 (SI').
4. Vittorie: sopra. FALLITO.
5. Cadute (`p2.cadute`): Southern Italy p3 18 / p1 18 / e2 16; Germany 7 / 8 / 14; Russia 33 / 32 / 29. Reddito italiano R8 / R12
   (`p2.per_round.N.reddito_italia`): p3 17,3 / 15,6, p1 22,0 / 21,2, e2 17,1 / 14,1. Esercito R12 (`p3.esercito_r12`): tedesco
   123,0 / 119,0 / 120,3, russo 18,4 / 20,3 / 27,3. Direzione prevalente (`p2.direzione_prevalente`) p3 MED 26 / FR 14, p1 MED
   25 / FR 15. Il Cairo (p3): portate in Egypt mare / terra / aria 9,8 / 3,8 / 2,3 a partita, 70 riprese, 13 attacchi alla
   minaccia, 39,1 PU a partita.
- Lettura: la leva B funziona sull'obiettivo locale (Egypt dell'Asse a R1 da 28 a 11 partite, quota dei round da 43% a 27%,
  reddito italiano R12 15,6 contro 21,2 di p1) ma non si traduce in vittorie: p3 = p1 (7 contro 8), entrambi sotto e2 (non
  significativo). La leva A sposta poco: i britannici arrivano sulle teste di ponte (45,8 unita' a partita) ma a fine round sono
  con gli USA solo nel 19% degli sbarchi (molti sbarchi USA sono su neutrali o fuori dai territori che il Regno Unito raggiunge
  nello stesso round). Mosca cade in 33/40 (e2 29): il costo della direzione MEDITERRANEO di P2 resta.

### Step P4 — tre indicazioni a Hard: USA pronti prima, Norvegia, fronte russo (2026-11-19)

Vedi "Tre indicazioni a Hard (step P4)" e "Scelte di P4". Tre interruttori lato Alleati dello Stratega (`usa_pronti`,
`norvegia_presto`, `russia_fronte`), indipendenti da `compiti` (spento in questa run), default spenti; ProAi (Hard) invariata
(4 agganci nuovi in `ProTuning` con default = Hard, `AbstractProAi.forgetStoredFactoryMove` mai chiamato da Hard).
- File nuovi: `ai/proplus/IndicazioniP4`, `GuerraVicina`, `FronteCasa`, risorsa `proplus/strategia/p4.json`, test
  `IndicazioniP4Test` (11); autoplay `MonitorP4`, `ConfrontoP4`, test `ConfrontoP4Test` (2). Modificati: `ProTuning`,
  `ProPurchaseAi`, `ProCombatMoveAi`, `ProNonCombatMoveAi`, `AbstractProAi`, `ProPlusAi` (inizio indicazioni, acquisto nella vista
  di guerra, registro dopo il non combattimento; `IndicazioniP4.interno` al posto di `instanceof DiaryRecorder`), `ProPlusTuning`,
  `RegistroDecisioni` (tipi e codici P4), `StrategaInterruttori`, `Stratega`, `ProfiloStratega`, `StrategistPanel` (3 caselle);
  autoplay `Monitor` (`round[].p4`), `Riepilogo` (blocco `p4`), `ConfrontoCompleta` (sezione "P4"); workflow `[completa]` = e2,
  q1-q4 x semi 1501-1540 (200 partite, costo API 0).
- Test locali: AI di game-core 672 (1 saltato; golden Hard, `NudoHardTest`, `DiaryNeutralityTest`, `CampagnaOmbraTest`,
  `IndicazioniP4Test`), `:ai:test` 13, `:proplus-autoplay:test` 54 + `ConfrontoP4Test` 2, `:game-headed:test` 94: verdi. JDK 25
  Temurin 25.0.1 da GitHub; Maven Central 429 ritentato.
- Diagnosi A: log di Hard (patch locale temporanea a `ProLogger` per stamparlo su stderr, NON committata), partite Hard vs Hard
  semi 1501 (4 round) e 1502 (7 round): vedi "Tre indicazioni a Hard".
- Prove locali, Asse impegno+assedio (quota 70), seme 1501, 12 round (le simulazioni dell'AI restano casuali: partite diverse
  anche a parita' di seme; una partita per configurazione NON e' una misura):
  - A prima versione (solo vista di guerra): USA R1-R3 `remaining` bombardieri/caccia, valore zona 101 = 0 ⇒ aggiunto il valore
    delle coste (scelta 1). Seconda: R1-R2 `sea` portaerei+cacciatorpediniere+caccia, R3 senza vista (l'Italia aveva dichiarato
    guerra a R2) ⇒ scelta 3; R4 tutto bombardieri (valore 0) ⇒ scelta 2. Versione finale q1: acquisti USA R1 / R2 / R3 / R4 =
    portaerei+cacciatorpediniere / portaerei+cacciatorpediniere+2 caccia / portaerei+2 caccia / 6 caccia (passo `sea`: Hard compra
    la superiorita' navale locale prima dei trasporti); trasporti R3 / R4 / R5 = 1 / 1 / 0, navi da guerra 6 / 6 / 9; 6 trasporti a
    R6; nessuno sbarco USA >= 6 unita' entro R12; sbarcate cumulate R6 / R8 / R10 = 2 / 10 / 27; Mosca non caduta entro R12. Nella
    q4 (tutte e tre): R4 6 trasporti + 6 truppe, trasporti R4 / R5 = 7 / 12, primo sbarco >= 6 a R6, sbarcate R6 / R8 / R10 = 10 /
    23 / 33; Mosca caduta a R9.
  - B (prima versione): Norway candidata di Hard britannico a R1 e R3 con priorita' 23,1 e 24,6 (peso 20 compreso), mai attaccata
    (Hard non raggiunge le sue soglie); a R2 e R4 non e' tra i bersagli possibili. Norway alleata solo a R6 nella q1 e q4 (presa da
    Hard senza il peso, R6). Nessuna correzione: e' la regola (Hard decide).
  - C prima versione: contrattacchi candidati e fatti (Romania, Bessarabia, Eastern Poland, Belarus...), Mosca tenuta fino a R12;
    BUG delle riparazioni (scelta 7) ⇒ corretto. Versione finale q3: 37 candidati, 9 fatti, 8 presi, 1 tenuto in difensiva, 0
    attacchi sotto la soglia standard 65 (le vittorie stimate dei contrattacchi fatti sono 87-100%: la soglia minima piu' bassa non
    e' servita in questa partita, la desiderata 80 riduce le unita' mandate); PU riparati 28, risparmiati 47; Mosca caduta a R10.
  - 0 eccezioni, 0 avvisi `[Pro+] P4` nei log.
- CI: `[completa]` = e2, q1, q2, q3, q4 x semi 1501-1540.

#### Autoplay in CI (run 44484486164, commit aa6ed3c, tutto verde, 200/200 partite [completa] senza chiave, semi 1501-1540, costo API 0)
0 errori del calcolatore (log), 0 stalli, 200/200 con un vincitore. Asse sempre impegno+assedio (quota 70). Numeri dalla sezione "P4" di
`riepilogo-generale.md` (blocco `p4` dei `riepilogo.json`, campo tra parentesi).

| Config | Alleati vince [IC 95%] | Fisher vs e2 | Mosca oltre R14 (`mosca_oltre_r14`) | Fisher |
|---|---|---|---|---|
| e2 Alleati Hard | 17/40 43% [29; 58] | - | 18/40 45% | - |
| q1 usa_pronti | 20/40 50% [35; 65] | 0,65 | 21/40 53% | 0,66 |
| q2 norvegia_presto | 23/40 58% [42; 71] | 0,26 | 20/40 50% | 0,82 |
| q3 russia_fronte | 17/40 43% [29; 58] | 1,00 | 16/40 40% | 0,82 |
| q4 tutte e tre | 15/40 38% [24; 53] | 0,82 | 23/40 58% | 0,37 |

- Nessuna configurazione 5+ vittorie sotto e2; nessuna differenza con p < 0,05.
- Criterio 1 (q1): primo sbarco USA >= 6 mediana R9 (`round_primo_sbarco_usa_6`, e2 R9): NO; sbarcate cumulate R6 6,9 (>= 10: NO),
  R8 15,1 (>= 22: NO) contro e2 2,7 / 12,2; trasporti USA R4 4,2 (>= 5: NO; e2 1,7); navi da guerra R3/R4/R5 5,2/6,8/7,9 (e2 1,0/1,6/3,4).
- Criterio 2 (q2): Norway alleata a fine R4 16/40 (>= 24: NO; e2 13), R6 33/40 (e2 30); UK perso 0 (= e2: SI'). Norway attaccata da
  Hard col peso in 10 turni su 160.
- Criterio 3 (q3): Ukraine russa a fine R6 10/40 (>= 16: NO; e2 11); riparazioni R4-R6 15,7 PU (sotto e2 15,5: NO), R1-R12 39,3 contro
  43,9; esercito russo R8 175,7 contro 176,9 (-1,2: di poco sotto, NO). Contrattacchi candidati 2750, fatti 1093, sotto la soglia
  standard 4, presi 984; tenuti in difensiva 120; PU risparmiati 1917.
- Criterio 4 (q4): nessun indicatore raggiunto (sbarcate R6/R8 4,5/12,7, trasporti R4 3,0, Norway R4 13, Ukraine R6 11, esercito russo R8 160,1).
- Lettura: q1 compra navi da guerra prima (portaerei, caccia) ma i trasporti arrivano comunque tardi; B e C cambiano poco le partite.

### Step P5 — USA: proporzione nei round di neutralita'; Norvegia: sbarco scortato (2026-11-19)

Vedi "Due leve (step P5)" e "Scelte di P5". Motivo (run P4 44484486164): `usa_pronti` porta Hard a comprare solo flotta (R4: 7,4
unita' di terra in patria, 4,2 trasporti, primo sbarco >= 6 al round mediano 9); `norvegia_presto` vede Norway ma Hard scarta lo
sbarco 43 volte per "transports_exposed". Due leve nuove, default spente; `usa_pronti`, `russia_fronte`, `compiti`,
`regno_unito_p3` spenti in questa run; Asse non toccato; ProAi (Hard) invariata (nessun aggancio nuovo in `ProTuning`).
- File nuovi: `ai/proplus/IndicazioniP5`, `ForzaSbarco`, `ScortaSbarco`, risorsa `proplus/strategia/p5.json`, test
  `IndicazioniP5Test` (9); autoplay `MonitorP5`, `ConfrontoP5`, test `ConfrontoP5Test` (2). Modificati: `ProPlusTuning`
  (`purchaseOrders`, `purchaseOrdersBought`, `strategyCapPercent`, `capitalGuardThreshold`, `checksLandingTransports`,
  `keepsLandingWithExposedTransports`, stati `p5a`/`p5b`), `ProPlusAi` (`startLevers`, `playLevers`, riga P4 del solo valore del
  mare solo con `usa_pronti`), `GuerraVicina.soloValoreMare` (anche con `usa_proporzione`), `IndicazioniP4.attivo`,
  `RegistroDecisioni` (tipi e codici P5), `StrategaInterruttori`, `Stratega`, `ProfiloStratega`, `StrategistPanel` (2 caselle);
  autoplay `Monitor` (`round[].p5`), `Riepilogo` (blocco `p5`), `ConfrontoCompleta` (sezione "P5"); workflow `[completa]` = e2,
  r1-r3 x semi 1541-1580 (160 partite, costo API 0).
- Test locali: AI di game-core 681 (1 saltato; golden Hard, `NudoHardTest`, `DiaryNeutralityTest`, `CampagnaOmbraTest`,
  `IndicazioniP4Test`, `IndicazioniP5Test`), `:ai:test` 13, `:proplus-autoplay:test` 58, `:game-headed:test` 94: verdi. JDK 25
  Temurin 25.0.1 da GitHub; Maven Central 429 ritentato.
- Prove locali, Asse impegno+assedio (quota 70), 1 partita per configurazione (NON e' una misura):
  - A (`usa_proporzione`, seme 1541, 10 round, versione finale): acquisti USA R1 / R2 / R3 / R4 in PU (terra / trasporti / navi /
    aerei) = 7/28/0/0, 14/21/0/0, 21/14/0/0, 12/28/20/0 (R1 4 trasporti per 7 truppe in patria; R2-R3 1 trasporto + 2 carichi;
    R4 1 trasporto, 1 corazzata di scorta - vittoria nemica in 91 SZ 96,9% → 18,4% - e 2 carichi; la terra in piu' sono i PU
    avanzati a Hard e il suo `upgrade`). Zona d'arrivo 105 SZ a R1 (minaccia 155 TUV, la scorta non basta: 0 PU possibili), poi 91
    SZ (minaccia 0 fino a R3). Fine R3: 10 trasporti, 6 truppe a bordo (3 trasporti caricati), 15 in patria. R4: Hard scarica e
    sposta: a fine R4 0 a bordo, 15 in patria, 10 "altrove" (in viaggio/basi), 14 trasporti; a fine R5 19 a Gibraltar (base), 2 in
    patria; R5 primo sbarco (Morocco 2); R6 Normandy Bordeaux 5 + Holland Belgium 4; R7 Western Germany 5; R9 Normandy 10 (primo
    sbarco >= 6 nello stesso territorio); sbarcate cumulate R6 / R8 / R10 = 11 / 16 / 46; trasporti USA persi entro R8 0; Mosca non
    caduta entro R10. Prove precedenti (corrette): difesa contro i britannici (scelta 1) e sottomarino di scorta (scelta 2).
  - B (`norvegia_presto+norvegia_scorta`, semi 1541-1545, 4-10 round): Norway candidata del Regno Unito a R1 in 3 partite su 5 e a
    R4 in una; in tutti i 4 casi Hard scarta per trasporti esposti e la scorta NON basta: 112 SZ con l'aviazione tedesca (155-165
    TUV) 100% anche con corazzata, incrociatore e 1-2 cacciatorpediniere (in un caso 92,6% con tutta la scorta; mancavano 2
    cacciatorpediniere). Sbarco annullato, nessuna nave mossa. R2-R3 Norway non e' tra i bersagli di Hard. Norway alleata a fine R4
    in 1 partita su 5 (presa dalla Russia).
  - 0 eccezioni, 0 avvisi `[Pro+] P5` nei log.
- CI: `[completa]` = e2, r1, r2, r3 x semi 1541-1580.


#### Autoplay in CI (run 44521293874, commit 6d75380, tutto verde al 1° tentativo, 160/160 partite [completa] senza chiave, semi 1541-1580, costo API 0)
0 errori del calcolatore e 0 eccezioni nei log, 0 stalli, 160/160 con un vincitore. Asse impegno+assedio (quota 70). Numeri dal blocco `p5`
dei `riepilogo.json` (campo tra parentesi).

| Config | Alleati vince [IC 95%] | Fisher vs e2 | Mosca oltre R14 (`mosca_oltre_r14`) | Fisher |
|---|---|---|---|---|
| e2 Alleati Hard | 13/40 33% [20; 48] | - | 16/40 40% | - |
| r1 usa_proporzione | 17/40 43% [29; 58] | 0,49 | 21/40 53% | 0,37 |
| r2 norvegia_presto+norvegia_scorta | 18/40 45% [31; 60] | 0,36 | 17/40 43% | 1,00 |
| r3 tutte e tre | 15/40 38% [24; 53] | 0,82 | 15/40 38% | 1,00 |

- Nessuna configurazione 5+ vittorie sotto e2; nessuna differenza con p < 0,05.
- Criterio 1 (r1): fine R3 >= 6 trasporti USA e truppe a bordo 36/40 (SI'; trasporti `usa_forza.3.trasporti` 8,9 contro e2 1,0, a bordo
  5,7); R4 terra in patria + a bordo (`usa_forza.4.terra_patria_o_bordo`) 18,7 media, >= 20 in 18/40 (NO; e2 36,5 tutta in patria); primo
  sbarco >= 6 mediana R8 (NO; e2 R9); sbarcate cumulate R6 6,4 (NO), R8 19,7 (NO) contro e2 2,8 / 11,1; trasporti USA persi entro R8 1,2
  (SI'). Acquisti USA R1-R3 (`usa_acquisti_pu`, terra/trasporti/navi/aerei) 7/28/0/0, 10/17/7/1, 16/11/9/1 (e2 35/0/0/0 a R1-R2: difesa
  contro i britannici); registro A: 157 turni di piano, 1645 PU trasporti, 1098 PU scorta, 228 carichi, convoglio regge 113/157, 221 truppe
  caricate nell'ultimo turno neutrale.
- Criterio 2 (r2): Norway alleata a fine R4 13/40 (>= 24: NO; e2 13); navi da guerra UK perse entro R4 6,3 contro 6,0 (<= e2+1: SI'); UK
  perso 0 (SI'). Registro B: 36 sbarchi su Norway scartati da Hard e scorta insufficiente, 0 scortati.
- r3: R3 >= 6 trasporti e truppe a bordo 40/40; R4 patria+bordo 19,6 (>= 20 in 22/40); primo sbarco >= 6 mediana R7; sbarcate R6/R8 9,0 /
  19,5; Norway R4 14/40, R6 33/40 (e2 29); B: 1 sbarco scortato (2 navi) e preso, 31 con scorta mancante.
- Forza USA R4 / R5 / R6 (medie, patria / a bordo / trasporti): e2 36,5/0/1,2, 37,1/0,1/6,0, 28,6/0,1/11,4; r1 13,2/5,5/12,4, 8,3/5,0/14,4,
  11,3/4,1/17,1. Dove sbarcano entro R10 (r1, somma): Western Germany 370, Normandy Bordeaux 199, Holland Belgium 136, Morocco 71.

### Step P6 — USA: sbarco concentrato; Norvegia anche con i trasporti esposti (2026-11-19)

Vedi "Due leve (step P6)" e "Scelte di P6". Motivo (run P5 44521293874): `usa_proporzione` porta la forza ma Hard la usa a gocce
(entro R8 2,4 sbarchi USA da 1-2 unita', 1,0 da almeno 6; primo >= 6 al round mediano 8); `norvegia_scorta` 0 sbarchi su 36 (la scorta
non arriva mai al 40% contro l'aviazione tedesca, Hard annulla per "transports_exposed"). Due leve nuove, default spente;
`compiti`, `regno_unito_p3`, `usa_pronti`, `russia_fronte`, `norvegia_scorta` spenti nelle run; Asse non toccato; ProAi (Hard)
invariata (nessun aggancio nuovo in `ProTuning`).
- File nuovi: `ai/proplus/IndicazioniP6`, `SbarcoConcentrato`, risorsa `proplus/strategia/p6.json`, test `IndicazioniP6Test` (14);
  autoplay `MonitorP6`, `ConfrontoP6`, test `ConfrontoP6Test` (2). Modificati: `ScortaSbarco` (modalita' esposta, perdite dei
  trasporti), `ProPlusTuning` (pesi di B, stato `p6a`), `ProPlusAi` (`playConcentratedLanding`, `playLevers`, `startLevers`),
  `RegistroDecisioni` (tipi e codici P6), `StrategaInterruttori`, `Stratega`, `ProfiloStratega`, `StrategistPanel` (2 caselle);
  autoplay `Monitor` (`round[].p6`), `Riepilogo` (blocco `p6`), `ConfrontoCompleta` (sezione "P6"); workflow `[completa]` = e2,
  s1-s4 x semi 1581-1620 (200 partite, costo API 0).
- Test locali: AI di game-core + `:ai` + `:proplus-autoplay` + `:game-headed` 860 (1 saltato, 0 falliti: golden Hard, `NudoHardTest`,
  `DiaryNeutralityTest`, `CampagnaOmbraTest`, test di P4 e P5), poi `IndicazioniP6Test` 14, `ConfrontoP6Test` 2, `NudoHardTest` 3,
  `IndicazioniP5Test` 9 dopo l'ultima correzione. JDK 25 Temurin 25.0.1 da GitHub; Maven Central 429 ritentato.
- Prove locali (Asse impegno+assedio quota 70, Alleati Stratega senza chiave; una partita per configurazione NON e' una misura):
  - A prima versione (solo trasporti carichi, seme 1581, 8 round): un solo intervento (R4, Morocco, 6 unita' dell'ondata di P5);
    poi nessun trasporto carico a inizio turno (Hard carica e scarica alle basi nello stesso turno) ⇒ domanda a Matteo ⇒ forza alle
    basi (scelta 1).
  - A con le basi (seme 1581, 10 round): R4 Normandy Bordeaux 6 unita' da Gibilterra (vittoria 98,9%, presa, persa nel turno
    tedesco), R5 Southern France 7 (presa, persa, 5 trasporti vuoti affondati), R7 Norway 9 (tenuta), R9 Western Germany 12 (presa,
    persa), R10 Chile 6 (neutrale filo-Asse: BUG ⇒ scelta 5). Germania, unita' di terra in Europa occidentale R3 / R4 / R6 / R8 / R10
    = 13 / 24 / 48 / 36 / 52 (totale 75 / 82 / 89 / 89 / 86); esercito russo (TUV) R6 / R8 / R10 = 180 / 135 / 96. Hard sbarca ancora
    a gocce dalle sue basi: Holland 4 (R8), Normandy 2 (R9), Sardinia 2 (R10).
  - A versione finale (seme 1582, 10 round): R5-R7 trasporti carichi in avvicinamento/raduno (71 SZ, poi 91 SZ), R6 Holland Belgium 8
    (presa, persa), R7 Denmark 6 (tenuta), R8 Normandy Bordeaux 11 da Gibilterra (presa, persa), R9 Poland 5 dalla Norvegia (presa,
    persa, 3 trasporti persi), R10 Holland Belgium 13 (presa); 0 turni oltre un round; 0 sbarchi su neutrali; trasporti USA persi 8.
    Germania in Europa occidentale R6 / R8 / R10 = 17 / 54 / 49 (totale 115 / 119 / 120); esercito russo 213 / 144 / 105.
  - B (`norvegia_presto+norvegia_esposta`, semi 1581-1584, 6 round): Norway mai candidata in 1581 (presa dalla Russia a R6); 1582 sbarco
    esposto R3 (2 meccanizzate, vittoria 100%, nessuna scorta che basta), Norway britannica R3-R6, trasporto perso nel turno tedesco;
    1583 R1 4 fanterie (minaccia 135 TUV, nessuna scorta disponibile), persa a R2, ripresa a R4 (Hard col peso) e tenuta fino a R6;
    1584 R3 4 fanterie, alleata a fine R3/R4/R6, trasporto perso; navi e trasporti britannici persi entro R4 5 + 5.
  - 0 eccezioni, 0 avvisi `[Pro+] P6` nei log.
- CI: `[completa]` = e2, s1, s2, s3, s4 x semi 1581-1620.

#### Autoplay in CI (run 44585482987, commit 9af2f42, tutto verde al 1° tentativo, 200/200 partite [completa] senza chiave, semi 1581-1620, costo API 0)
0 errori del calcolatore e 0 eccezioni nei log; **1 stallo** al tetto di 60 round (e2 seme 1614, Alleati di Hard), 199 con un vincitore. Asse
impegno+assedio (quota 70). Numeri dalla sezione "P6" di `riepilogo-generale.md` (blocco `p6` dei `riepilogo.json`, campo tra parentesi).

| Config | Alleati vince [IC 95%] | Fisher | Mosca oltre R14 (`mosca_oltre_r14`) | Fisher |
|---|---|---|---|---|
| e2 Alleati Hard | 14/40 35% [22; 50] (1 stallo) | - | 14/40 35% | - |
| s1 usa_proporzione | 10/40 25% [14; 40] | -4 vs e2, p 0,47 | 12/40 30% | p 0,81 |
| s2 + sbarco_concentrato | 19/40 48% [33; 63] | +5 vs e2 p 0,36; **+9 vs s1 p 0,062** | 18/40 45% | vs e2 p 0,49; vs s1 p 0,25 |
| s3 norvegia_presto+norvegia_esposta | 12/40 30% [18; 45] | -2 vs e2, p 0,81 | 14/40 35% | p 1,00 |
| s4 tutte e quattro | 18/40 45% [31; 60] | +4 vs e2, p 0,49 | 23/40 58% | +9 vs e2, p 0,072 |

- Nessuna configurazione 5+ vittorie sotto e2; nessuna differenza con p < 0,05.
- Criterio 1 (s2): primo sbarco USA >= 6 mediana **R5** (`round_primo_sbarco_usa_6`; e2 R9, s1 R8): SI'; sbarchi >= 6 entro R8 2,9 a partita
  (`sbarchi_usa_6_entro_r8`; s1 1,0): SI'; sbarcate cumulate R6 22,8 (>= 12: SI'), R8 38,1 (>= 24: SI') (`usa_sbarcate_cumulate`; s1 6,8 / 19,6);
  turni con truppe a bordo oltre un round (`registro.sc_turni_oltre_un_round`) **6 turni (16 trasporti) in 40 partite: NO**; trasporti USA persi
  entro R8 (`usa_trasporti_persi_r8`) **7,5 a partita, oltre 5** (s1 2,3, e2 0,4), in tutta la partita 15,3 (s1 7,5). Registro: 504 sbarchi in forza
  (5373 unita', 10,7 per sbarco), 9 dopo l'attesa, presi 466 su 509, ancora alleati un round dopo 261 su 490, 474 trasporti persi nel turno nemico
  dopo lo sbarco. Dove entro R10: Holland Belgium 303, Southern France 299, Spain 255, Morocco 242, Normandy Bordeaux 239, Southern Italy 234.
- Criterio 2 (s2 / s1 / e2): tedeschi in Europa occidentale R6 / R8 / R10 24,7 / 34,7 / 40,1 contro 22,8 / 32,4 / 40,5 e 21,6 / 35,7 / 39,3 (quasi
  uguali); esercito russo (TUV) R8 / R10 174,8 / 143,6 contro 167,5 / 114,0 e 151,2 / 120,9; Roma cade 26/40 (s1 13, e2 18), Berlino 20/40 (10, 16).
- Criterio 3 (s3): Norway alleata a fine R4 **23/40 (>= 24: NO, di uno)** (e2 6); reddito tedesco R4 / R6 45,4 / 48,7 contro 45,9 / 48,2;
  trasporti / navi da guerra UK persi entro R4 1,6 / 5,6 contro 1,0 / 5,9; UK perso 0 = e2. Registro B: 39 sbarchi esposti (30 presi, 82 unita'),
  scorta che basta 0, 9 tenuti ma non eseguiti da Hard, trasporti persi nel turno dopo 30 su 42.
- Criterio 4 (s4): primo >= 6 mediana R4, >= 6 entro R8 3,4, sbarcate R6 / R8 24,7 / 41,8, trasporti USA persi R8 7,3; Norway R4 22/40; Mosca oltre
  R14 23/40; esercito russo R8 / R10 176,8 / 147,9.
- Criterio 5: 1 stallo (e2: NO), 0 errori del calcolatore.

### Step P7 — tre leve: niente neutrali, ponte del Regno Unito, truppe britanniche pronte (2026-11-19)

Vedi "Tre leve (step P7)" e "Scelte di P7". Motivo (run P6 44585482987): `sbarco_concentrato` porta gli USA a sbarcare in forza dal R5 ma
le teste di ponte restano sole (tenute un round dopo 261/490) e parte degli sbarchi va su neutrali (Spain 255 unita' entro R10).
- File nuovi: `ai/proplus/IndicazioniP7`, `PonteRegnoUnito`, risorsa `proplus/strategia/p7.json`, test `IndicazioniP7Test`; autoplay
  `MonitorP7`, `ConfrontoP7`, test `ConfrontoP7Test`. Modificati: `ProTuning` (+`allowsPoliticalAction`, `excludesAttackTarget`, default =
  Hard), `ProPoliticsAi` (2 filtri), `ProCombatMoveAi` (1 filtro), `ProPlusTuning`, `ProPlusAi`, `ForzaSbarco` (2 metodi visibili nel
  pacchetto), `StrategaInterruttori`, `RegistroDecisioni`, `Stratega`, `ProfiloStratega`, `StrategistPanel` (3 caselle); autoplay `Monitor`,
  `Riepilogo` (blocco `p7`, `p7_eventi`), `ConfrontoCompleta`; workflow (gruppi di 5 partite per job, `partite.json`, `[prova7]`).
- Prova breve in CI (`[prova7]`, s5/c1/c2 x semi 1621-1625), 3 giri: giro 1 (run 44620609614) eventi del monitor non nel riepilogo, righe di
  `ponte_pronti` scritte sulle copie della simulazione; giro 2 (run 44628533291) peso di `ponte_uk` mai scattato (combattimento pianificato
  sulla copia), rinforzi 8 su 35 casi (13 non raggiungibili, 14 esposti); giro 3 (run 44636391561, commit 96236ec): s5 0 guerre e 0 attacchi
  alleati su Neutral_True (316 righe GUERRA_NEUTRALI_ESCLUSA); c1 19 rinforzi, rinforzati tra i raggiungibili >= 2 unita' 19/32 (59%) contro
  14/43 (33%) di s5 (rinforzi di Hard da solo), peso d'attacco scattato 1 volta (un solo T dell'Asse nelle 5 partite); c2 unita' britanniche in
  patria a inizio turno R4/R6/R8 9,6/6,0/9,4 contro 11,4/5,6/7,4 di c1 (piu' alte solo in media, di poco; 43 righe "oltre capacita'").
- Run lunga: run 44643856735 (commit 60d7e6a; la prima, 44641570445, era fallita per le uscite del job oltre 1 MB). Il job
  `publish` e' andato in memoria esaurita leggendo i 1080 riepiloghi ⇒ modalita' `[ripubblica]` (nessuna partita: il publish
  scarica UNA ALLA VOLTA, con ritentativi, gli artefatti della run 44643856735 - con `download-artifact` e `run-id` GitHub
  risponde col limite secondario delle richieste, run 44724639523 - e rifa' confronto e zip; heap 12 GB; oltre 300 partite
  `RiepilogoGenerale` non tiene in memoria `stratega_llm.*.difesa`/`ombra` e `ombra_dettagli`). Zip pubblicato dalla run
  44728221325 (commit 1349253). Il numero della run da ripubblicare e' scritto nel workflow.

#### Autoplay in CI (run 44643856735 + 44728221325, 1080 partite [completa] senza chiave, semi 1621-1740, costo API 0)
1078 completate, 2 in errore del calcolatore ("Can't calculate while operation is still running!": c1 seme 1718, c5 seme 1633,
contate come non vinte nella tabella del riepilogo: qui escluse), 2 stalli al tetto di 60 round (s5, c5). Asse impegno+assedio
(quota 70) in tutte.

| Config | Alleati vince | Mosca oltre R14 | Roma / Berlino cadono | Sbarchi USA >= 6 rinforzati dal UK (tra i raggiungibili) |
|---|---|---|---|---|
| e2 Hard | 49/120 41% | 52 | 53 / 50 | 34% |
| s1 usa_proporzione | 47/120 39% | 57 | 54 / 48 | 32% |
| s2 Base | 47/120 39% | 53 | 62 / 50 | 24% |
| s5 Base + niente_neutrali | 66/120 55% | 75 | 83 / 67 | 24% |
| c1 Base + ponte_uk | 57/119 48% | 62 | 70 / 57 | 57% |
| c2 c1 + ponte_pronti | 54/120 45% | 63 | 72 / 54 | 57% |
| c3 Base + niente_neutrali + ponte_uk | 60/120 50% | 66 | 80 / 61 | 61% |
| c4 c3 + ponte_pronti | 60/120 50% | 61 | 82 / 62 | 59% |
| c5 c4 + norvegia | 63/119 53% | 70 | 80 / 64 | 60% |

- Confronti (Fisher, vittorie / Mosca oltre R14): s2/e2 p 0,90 / 1,00; s2/s1 1,00 / 0,70; **s5/s2 0,020 / 0,006**; c1/s2 0,19 / 0,24;
  c2/c1 0,70 / 1,00; c4/s2 0,12 / 0,37; c5/c4 0,70 / 0,24. Solo `niente_neutrali` esce dal rumore (+19 vittorie, +22 Mosca oltre
  R14; con 7 confronti Bonferroni 0,007: passa solo la misura su Mosca). s5 contro e2: 66 contro 49, p 0,038.
- Criteri: e2 41% (30-45%: SI'); s5, c3-c5 0 guerre e 0 attacchi alleati a Neutral_True (SI'; 7.688-8.121 guerre escluse per
  configurazione), contro 43-53 partite su 120 con guerra aperta dagli Alleati senza la leva; quota di rinforzo UK c1 57% contro
  s2 24% (SI'); test verdi (SI').
- Ponte: rinforzi 490-555 per configurazione (4.020-4.680 unita'), ma le teste di ponte rinforzate sono tenute un round dopo il
  62-68% (s2 85%: senza la leva il Regno Unito rinforza solo dove e' gia' facile), senza rinforzo 49-52%. Peso d'attacco 84-112
  volte. `ponte_pronti`: nessun effetto misurabile (F4: terra britannica in patria uguale a c1).
- `sbarco_concentrato` (s2 contro s1): nessun effetto sulle vittorie in 240 partite (in P6 +9, p 0,062: non confermato); sbarchi
  USA in forza sull'Asse raddoppiati (R6 21,7 contro 8,8) e trasporti USA persi entro R8 6,6 contro 2,0.

### Step P9+P10 — ponte concentrato, conferma di niente_neutrali (2026-11-20)

Vedi "Ponte concentrato (step P9+P10)" e "Scelte di P9+P10". File nuovi: `ai/proplus/PonteConcentrato`, risorsa
`proplus/strategia/p9.json`, test `PonteConcentratoTest` (5); autoplay `ConfrontoP9` + `ConfrontoP9Test` (4). Modificati:
`PonteRegnoUnito` (4 metodi e `Viaggio` visibili nel pacchetto, logica invariata), `IndicazioniP7.attivo` (PONTE_UK spento con il
concentrato), `ProPlusAi.playLevers`, `StrategaInterruttori`, `RegistroDecisioni` (tipo e 6 codici), `Stratega`, `ProfiloStratega`,
`StrategistPanel` (casella); autoplay `MonitorP7` (teste di ponte e contrattacchi), `ConfrontoP7` (colonna USA sbarcate),
`Riepilogo` (blocco `p9`), `ConfrontoCompleta` (sezione); workflow `[prova9]`, `[completa]` = e2, n1, s2, s5, c3, d1, d2 x semi 1741-1860.
- Test locali: `PonteConcentratoTest`, `IndicazioniP7Test`, `NudoHardTest`, `:proplus-autoplay:test` verdi (JDK 25 da apt).
- Prova breve: CI `[prova9]` run 44745693981 (5/5 partite d1 verdi; gli artefatti delle partite non si scaricano dalla sandbox: host
  Azure bloccato) + 3 partite locali (seme 1741 completa, 1742/1743 fino al R16/R12, interrotte dal riavvio del container). 44 turni
  britannici: 1 rinforzo (Spain R7, vittoria Asse 77% -> 0%, 9 unita' mandate su 9), nessun round con piu' di un bersaglio;
  nessun candidato 32, trasporti esposti 7, nessuno sotto soglia 3, gia' sicuro 1. Vittoria dell'Asse DOPO sui 12 candidati:
  0, 0, 0, 0, 44,8, 100 x 7. Agisce quasi mai: soglia NON abbassata (regola del prompt), run lunga lanciata comunque.

#### Autoplay in CI (run 44754198596, commit 9b68a7c, tutto verde al 1° tentativo, 840/840 partite [completa] senza chiave, semi 1741-1860, costo API 0)
0 errori del calcolatore, 0 stalli, 840 con un vincitore. Zip scaricato dalla sandbox con `gh api -H "Accept: application/octet-stream"
repos/.../releases/assets/<id>` (`gh release download` usa GraphQL, bloccato). Numeri dalla sezione "P9+P10" di `riepilogo-generale.md`.

| Config | Alleati vince | Mosca non caduta R14 | Roma / Berlino cadono | USA sbarcate R6/R8/R10 | Trasporti persi R8 USA/UK | Teste prese / contrattaccate / tenute |
|---|---|---|---|---|---|---|
| e2 Hard | 50/120 42% | 50 | 60 / 51 | 2,9 / 16,0 / 31,8 | 0,8 / 1,9 | 355 / 40% / 73% |
| n1 niente_neutrali | 53/120 44% | 54 | 66 / 56 | 1,4 / 10,3 / 25,9 | 0,7 / 1,9 | 358 / 49% / 68% |
| s2 Base | 53/120 44% | 61 | 77 / 54 | 24,2 / 41,8 / 62,7 | 6,3 / 1,6 | 1180 / 53% / 58% |
| s5 Base+nn | 61/120 51% | 70 | 80 / 64 | 22,3 / 37,0 / 55,6 | 6,7 / 1,9 | 1320 / 58% / 54% |
| c3 s5+ponte_uk | 74/120 62% | 78 | 83 / 75 | 22,9 / 37,8 / 57,8 | 7,2 / 2,2 | 1195 / 50% / 58% |
| d1 Base+ponte_conc | 53/120 44% | 59 | 69 / 53 | 25,0 / 39,8 / 60,6 | 6,2 / 1,9 | 1060 / 51% / 61% |
| d2 s5+ponte_conc | 67/120 56% | 76 | 82 / 68 | 24,9 / 38,9 / 58,9 | 7,0 / 2,0 | 1213 / 56% / 55% |

- Confronti dichiarati (Fisher, vittorie / Mosca): n1-e2 0,79 / 0,70; s5-s2 0,37 / 0,30; s5-n1 0,37 / 0,052; d1-s2 1,00 / 0,90; d2-s5 0,52
  / 0,51; d2-c3 0,43 / 0,89. Nessuno sotto 0,05. Fuori dai dichiarati: c3-s2 0,010, c3-s5 0,12.
- `niente_neutrali` sopra la Base: P7 +19 (p 0,020), qui +8 (p 0,37); somma delle due run s5 127/240 contro s2 100/240, p 0,017.
  Da solo sopra Hard (n1): +3, niente. 0 guerre e 0 attacchi alleati a Neutral_True con la leva (senza: 52-56 partite su 120).
- `ponte_concentrato`: agisce 0,5-0,6 volte a partita (d1 63 rinforzi su 2310 turni britannici, d2 69 su 2521), sempre un solo bersaglio
  con tutto il carico (12-14 unita'); motivi: nessun candidato 71%, nessuno sotto soglia 11-13%, esposti 9-11%, gia' sicuro 5-6%. Vittoria
  Asse DOPO sui candidati: <35 34%, 35-65 3%, 65-85 3%, >=85 59-69%. Bersagli scelti tenuti 82-86%. Nessun effetto sulle vittorie.
- `ponte_uk` (c3) 74/120 contro 60/120 in P7 (stesso codice): varianza tra run; somma c3 134/240 contro s5 127/240 (p 0,58).

### Step P11 — pannello a due caselle, Alleati consigliati contro l'Asse di Hard (2026-11-21)

Vedi "Pannello a due caselle (step P11)" e "Scelte di P11". File nuovi: test `PannelloConsigliatiTest` (7, game-core); autoplay
`ConfrontoP11` + `ConfrontoP11Test` (2). Modificati: `ProfiloStratega` (combinazioni consigliate, `normalizza`, marcatore `pannello=p11`),
`StrategistPanel` (due caselle al posto di 17), `StrategistPanelTest` (+3), `LEGGIMI.txt`, autoplay `ConfrontoCompleta` (sezione P11),
workflow `[completa]` = h0, h3 semi 1861-2100 + h1, h2 semi 1861-1980 (Asse = Hard; job in ordine di priorita'). Nessuna regola di
gioco, interruttore, soglia, acquisto o movimento cambiato; `Stratega.registra` invariato.
- **Fuori perimetro, necessario**: `aggiorna.ps1` estrae lo zip con `[IO.Compression.ZipFile]::ExtractToDirectory(zip, dir)` invece di
  `Expand-Archive`. Sul runner windows-latest (nov 2026) `Expand-Archive` di PowerShell 5.1 fallisce con "Cannot find an overload for
  ExtractToDirectory and the argument count: 3" (modulo Archive piu' nuovo): 43 controlli falliti in `powershell-tests` (run 44877135924,
  partito perche' il commit toccava `proplus/dist/LEGGIMI.txt`) e build saltata. Con la correzione verde (run 44879314053).
- Test locali (JDK 25 da apt): AI di game-core, `:game-headed:test`, `:proplus-autoplay:test` verdi; unico fallito
  `ContentDownloaderIntegrationTest` (rete della sandbox). PMD: solo violazioni preesistenti in file non toccati.

#### Autoplay in CI (run 44879314053, commit 3964455, tutto verde al 1° tentativo, 720/720 partite [completa] senza chiave, costo API 0)
0 errori del calcolatore, 2 stalli al tetto di 60 round (h0, h1). Asse = Hard puro in tutte. Numeri dalla sezione "P11" di
`riepilogo-generale.md`.

| Config | Partite | Alleati vince | Roma / Berlino / Mosca / Londra cadono (round mediano) | Fine (mediana) | USA sbarcate R6/R8/R10 | Trasporti persi R8 USA/UK |
|---|---|---|---|---|---|---|
| h0 Hard | 240 (1 stallo) | 143 60% [53; 66] | 159 R17 / 146 R20 / 108 R10 / 4 | R21 | 3,3 / 17,5 / 35,1 | 0,6 / 2,3 |
| h3 consigliati | 240 | 160 67% [60; 72] | 194 R17 / 162 R19 / 87 R12 / 3 | R22 | 22,0 / 37,5 / 55,6 | 5,7 / 2,0 |
| h1 niente_neutrali | 120 (1 stallo) | 65 54% [45; 63] | 77 R18 / 65 R20 / 63 R11 / 1 | R23 | 1,3 / 12,9 / 29,3 | 0,5 / 2,4 |
| h2 proporzione+sbarco | 120 | 71 59% [50; 68] | 80 R17 / 71 R19 / 53 R12 / 1 | R21 | 23,6 / 38,5 / 60,4 | 6,0 / 1,9 |

- Confronti dichiarati (Fisher, vittorie alleate): **h3-h0 160/240 contro 143/240, p 0,130**; h1-h0 (semi fino a 1980) 65/120 contro
  73/120, p 0,361; h2-h0 71/120 contro 73/120, p 0,895. Fuori dai dichiarati: h3-h0 sugli stessi 120 semi 76 contro 73, p 0,79.
- Regola di chiusura dichiarata prima: h3 non e' peggiore di h0 (+17, a favore, dentro il rumore) ⇒ **la configurazione consigliata resta
  la versione alleata definitiva**. h0 60% dentro il riferimento Hard contro Hard 55-75%.
- Neutrali: h3 e h1 0 guerre e 0 attacchi alleati a Neutral_True (h0 109/240 partite con guerra, h2 54/120).
- Contro l'Asse di Hard nessuna leva da sola sposta le vittorie; la combinazione da' +7 punti non significativi. Mosca cade meno con h3
  (87 contro 108), Roma di piu' (194 contro 159). Gli sbarchi USA anticipati costano trasporti (5,7 contro 0,6 persi entro R8).

### Step P12 — Alleati finali a sei interruttori, quattro leve dell'Italia misurate in tutte le combinazioni (2026-11-21)

Vedi "Leve dell'Italia e Alleati finali (step P12)" e "Scelte di P12". File nuovi: `ai/proplus/LeveItalia`, risorsa
`proplus/strategia/p12.json`, test `LeveItaliaTest`; autoplay `MonitorP12`, `ConfrontoP12`, test `ConfrontoP12Test`. Modificati:
`ProfiloStratega` (sei interruttori, marcatore `pannello=p12`), `StrategistPanel` (testo), `LEGGIMI.txt`, `PannelloConsigliatiTest`,
`StrategistPanelTest`, `StrategaInterruttori` (+4), `RegistroDecisioni` (4 tipi, 5 codici), `ProTuning` (+`buysOwnSeaUnits`, default
true), `ProPurchaseAi` (difesa navale e passo navale solo se `buysOwnSeaUnits`), `ProPlusTuning`, `ProPlusAi`, `Impegno` (spola italiana
spenta con una leva di mare); autoplay `Monitor`, `Riepilogo` (blocco `p12`), `RiepilogoGenerale` (oltre 1200 partite), `ConfrontoCompleta`;
workflow `[prova12]`, `[completa]` P12 in tre blocchi (`play`/`play2`/`play3`, `publish1`/`publish2`/`publish`).
- Test locali (JDK 25 da apt): AI di game-core (91 classi), `:game-headed:test` (StrategistPanelTest), `:proplus-autoplay:test` verdi.
- Prove locali (3 partite da 8 round, seme 2101-2103): `italia_est` 14-23 italiani in sud Russia R4-R7; `italia_africa` 2-4 unita'
  scaricate a turno ad Alessandria/Egitto; `capitale_minima` guarnigione 0 senza minaccia, 13-16 con minaccia; trovati e corretti: Hard
  comprava navi oltre il tetto (gli ordini dell'impegno "flotta" per l'Italia) ⇒ ordini P12 anche vuoti con una leva di mare + hook
  `buysOwnSeaUnits`; trasporti che caricavano solo dal porto della capitale; destinazione di B fuori dal fronte meridionale.

#### Prova breve in CI (run 44930230989, commit 1667f4f, tutto verde, 30 partite [prova12], semi 2101-2105, contro Alleati Hard)
Un solo giro. Medie su 5 partite (H0000 = solo assedio):
- `italia_est` (H1000): italiani in sud Russia a R6 (regione P12: Bessarabia, Ucraina e oltre) 14,4 contro 9,2 di H0000: SI' (>= 3); con
  la regione di R4 (Caucasus, Rostov, Volgograd, ...) 0,2 contro 1,6: la leva porta gli italiani in Bessarabia/Ucraina, non oltre;
  80-464 mosse a partita.
- `italia_africa` (H0100): unita' portate in Africa entro R8 5,2 contro 0: SI'; round con Egitto dell'Asse R2-R8 5,4 contro 4,6.
- `capitale_minima` (H0010): guarnigione richiesta che sale con la minaccia (2 -> 10-26): SI'; italiani in Italia R4-R6 15,3 contro
  12,7: NO (da sola la leva non manda altrove le unita' libere e compra fanterie per la capitale; con B, H1111 11,7).
- `italia_gibilterra` (H0001): presa in 2/5 (criterio 3/5: NO), tenuta 6 round in entrambe (SI'); H0000 0/5.
- tutte e quattro (H1111): un compito di mare per turno (per costruzione), turni con spesa per il mare oltre il tetto 0: SI'.
- Corretto dopo la prova (giro 1): nel blocco `p12` configurazione e vincitore erano vuoti (il blocco si scrive prima della vittoria):
  ora ricalcolati dal riepilogo nella sezione; `mare_entro_tetto` solo con una leva di mare; navi italiane che possono bombardare,
  gia' nella zona di sbarco, nella stima dello sbarco su Egitto/Gibilterra. Run lunga lanciata dopo questo giro (Gibilterra resta
  sotto il criterio: dichiarato).

#### Autoplay in CI (run 44937514617 + ripubblicazione 45061356439, commit 63033bb, 2400 partite [completa] senza chiave, costo API 0)
Tre blocchi in sequenza (contro H, contro F, parte alleata), 5 partite per job. publish2 e publish finale falliti nel download di
tutti gli artefatti insieme ("Artifact download failed after 5 retries"; publish1 con 192 artefatti era riuscito) => `[ripubblica]`
sulla run 44937514617 (download uno alla volta, diari tolti per il disco: le partite pesano ~5,7 MB l'una, 80% diari). 2397 valide,
3 errori del calcolatore ("Can't calculate while operation is still running!": H0010, H1100, F0000), 8 stalli.
- Vittorie dell'Asse: H0000 73/120 (Alleati 39%, dentro 30-45%), F0000 50/119; nessuna leva cambia le vittorie (Fisher su tutte:
  est p 0,72, africa 0,66, capitale 0,86, gibilterra 0,056; regressione: solo l'avversario F conta, OR 0,56). Migliore delle 16
  sommate: 0100 (solo africa) 71/120 contro 0000 123/239: dentro il rumore.
- Effetti misurati: `italia_est` porta 14-18 italiani nel sud della Russia a R6 (8 senza) ma Roma cade entro R16 457/959 contro
  290/1078 (OR 3,58) e Mosca entro R12 di piu' contro F (185/480 contro 154/539); `capitale_minima` Roma entro R16 276/959 contro
  471/1078 (annulla il danno di est: interazione OR 0,33); `italia_africa` 2-4 unita' in Africa entro R8, round con l'Egitto
  dell'Asse invariati; `italia_gibilterra` presa in 27-63 partite su 120 (senza: 20/239), tenuta > 2 round in circa meta'.
  Tetto del mare rispettato (0 turni fuori).
- Alleati: h5 94/120 contro h3 90/120 (p 0,65), F0000 68/119 contro a3 63/120 (p 0,52), F0000 contro H0000 68/119 contro 47/120
  (p 0,007). Neutrali veri: 0 guerre e 0 attacchi alleati con nucleo o Alleati finali (H0000: 62/120). Gli Alleati finali restano.

### Step P13 — tre leve in disegno fattoriale: taranto, fabbriche_tenute, bombardamento_mosca (2026-11-22)

Vedi "Tre leve in disegno fattoriale (step P13)" e "Scelte di P13". File nuovi: `ai/proplus/LeveP13`, `Taranto`, `FabbricheTenute`,
`BombardamentoMosca`, risorsa `proplus/strategia/p13.json`, test `LeveP13Test` (5); autoplay `MonitorP13`, `ConfrontoP13`, test
`ConfrontoP13Test` (3). Modificati: `StrategaInterruttori` (+3), `RegistroDecisioni` (3 tipi, 8 codici), `ProPlusAi` (Taranto nel
combattimento, leve nel non combattimento, trattenute, `place`), `ProPlusTuning.reviewAttacks` (raid della leva al posto di
`Assedio.bombarda` solo se acceso), `Impegno` (bombardiere della leva dalla quota dell'assedio); autoplay `Monitor`, `Riepilogo`
(blocco `p13`), `ConfrontoCompleta`, `ConfrontoP12.bonus` (visibile nel pacchetto); workflow `[prova13]`, `[completa]` P13.
- Test locali (JDK 25 da apt): AI di game-core, `:proplus-autoplay:test`, spotless verdi. Prove locali (3 partite da 8-10 round):
  Taranto 85% stimato (58% con le sole forze del Mediterraneo), flotta italiana distrutta, scramble visto; bombardamento: prima
  versione con raid solo da R6 (bombardieri usati da Hard e lontani) ⇒ trattenuti tutti dalla guerra + volo alla base.

#### Prova breve in CI (run 45074657393, commit 31f49e9, tutto verde, 20 partite [prova13], semi 2221-2225), un giro
- `taranto` (100): eseguito 5/5 (vittoria stimata 81-99%, con le sole forze del Mediterraneo 49% di media), vinto 5/5, scramble
  italiano 5/5; caccia di Londra 2 in 2 partite e 0 in 3 (vittoria tedesca stimata su Londra senza un caccia oltre il 30%): SI'.
  Flotta italiana R2 2,8 contro 5,4 di 000; round con l'Egitto dell'Asse R2-R8 1,8 contro 3,6.
- `fabbriche_tenute` (010): guarnigione registrata (183 righe turno x fabbrica, richiesta media 4,7, mancanti 0,8): SI'; riprese russe
  non inferiori (Ucraina 2/5 contro 2/12, Leningrado 2/5 contro 8/15 su 5 partite): NO. Motivo visto nei registri: la guarnigione
  costruita nel non combattimento (fino a 28 unita') viene usata da Hard negli attacchi del turno tedesco dopo (regola del testo:
  prima gli attacchi di Hard, nessuno cancellato).
- `bombardamento_mosca` (001): raid in 37 turni su 107 turni tedeschi in guerra (prima che il fronte sia entro 3 caselle da Mosca un
  bombardiere non puo' andare e tornare), 2,3 bombardieri e 9,3 di danno per raid: parziale; prodotte a Mosca R4-R8 36,8 contro
  29,6: NO. Gia' senza leva l'assedio bombarda Mosca (riparazioni russe R4-R8 31 contro 30).
- Nessuna correzione: la run lunga e' lanciata dopo il primo giro (dichiarato nel REPORT).


#### Autoplay in CI (run 45078641105, commit 3afc105, 1194/1200 partite [completa] senza chiave, semi 2221-2340, costo API 0)
Job falliti 2: b1-g049 (seme 2245, upload dell'artefatto fallito: 5 partite perse: 000, 001, 010, 011, 100) e b1-g100 (seme 2270: 110
con l'errore noto del calcolatore "Can't calculate while operation is still running!"). Publish finale verde (download uno alla volta).
Valide 1193, 6 stalli al tetto di 60 round. Numeri dalla sezione "P13" di `riepilogo-generale.md`.

| Config | Valide | Asse / Alleati | Mosca <= R10 / R12 | Roma <= R16 | Berlino cade |
|---|---|---|---|---|---|
| 000 | 119 | 55 / 64 | 22 / 39 | 47 | 65 |
| 001 | 119 | 44 / 74 | 15 / 27 | 46 | 76 |
| 010 | 119 | 47 / 71 | 19 / 32 | 40 | 72 |
| 011 | 119 | 46 / 73 | 18 / 31 | 46 | 73 |
| 100 | 119 | 37 / 81 | 19 / 32 | 55 | 83 |
| 101 | 120 | 36 / 84 | 21 / 27 | 56 | 86 |
| 110 | 119 | 35 / 84 | 25 / 34 | 65 | 84 |
| 111 | 120 | 28 / 92 | 10 / 15 | 63 | 94 |
| r0 | 120 | 36 / 82 | 11 / 17 | 40 | 84 |
| r1 | 120 | 34 / 85 | 11 / 19 | 47 | 85 |

- Effetto (Fisher, soglia 0,0167): **taranto** vittorie Asse 136/478 contro 192/476 (p < 0,001), Roma entro R16 239 contro 179 (p <
  0,001), Mosca entro R12 p 0,12; **fabbriche_tenute** nulla (vittorie p 0,31, Mosca 0,37, Roma 0,56); **bombardamento_mosca** Mosca entro
  R12 100/478 contro 137/476 (p 0,006: cade MENO, contro l'Asse), vittorie p 0,17, Roma p 0,85. Regressione: solo taranto (OR 0,61, p
  0,033), coppie p 0,72-0,90. r1 contro r0 (Asse di Hard): Alleati 85 contro 82, p 0,78.
- Meccanismo: taranto eseguito 1196/1197 partite con la leva, UK vince a 97 76-90%, scramble 97-99%, caccia di Londra 0 nel 71-88% dei
  casi; flotta italiana R2 3,3 contro 4,8; bonus italiano R4-R6 5,4 contro 7,2; Egitto dell'Asse R2-R8 3,3 contro 3,8 round. Fabbriche:
  guarnigione richiesta 4,6-5,4, presente 3,5-4,0, mancanti 1,1-1,4; riprese di Ucraina 54% contro 56%, Leningrado 68% contro 70%.
  Bombardamento: raid in ~1/3 dei turni in guerra, 2,1-2,2 bombardieri, danno 9,0-9,5 per raid, 0,4 persi; ~400 bombardieri comprati in 120
  partite; prodotte a Mosca R4-R8 34,1 contro 33,5, danno tedesco 33,5 contro 34,1: la leva non aggiunge danno (l'assedio gia' bombarda).
- Perdite tedesche R1 (1194 partite, TUV media ± ds): France 29,7 ± 12,3, 110 SZ 32,2 ± 20,8 (918 partite), 111 SZ 19,2 ± 14,3 (794),
  Yugoslavia 7,0 ± 4,2, Southern France 5,0 ± 4,6.

### Step PF1 — una sola voce "Pro+ (Europe 1940)", caselle accese di default, taranto negli Alleati consigliati (2026-11-23)

- Vedi "Partita vera: una sola voce Pro+ (Europe 1940) (step PF1)". Nessuna partita autoplay lanciata: le configurazioni autoplay non
  cambiano (stesse classi, nessun profilo in CI).
- Test: `PannelloConsigliatiTest` (riscritto, 13), `StrategistPanelTest` (caselle: 6), `ProPlusSettingsDialogTest` (+1),
  `HeadedPlayerTypesTest` (voci vecchie nascoste ma caricabili, +3 al posto di 3).
- Salvataggio `R4_russia_no_fabbriche_usa_neutrali.tsvg` NON ricevuto nella sessione: la diagnosi viene dal codice.
- Continuazione (stesso giorno): PR #1 unita in `proplus` (46969b1), release `proplus-latest` ripubblicata (build 2026-11.16.16062).
  Le 18 violazioni PMD dei file vecchi restano fuori (check `build` delle PR rosso per quelle). Tracciamento e tipo autoplay
  `europa1940` (sopra). Test: `PannelloConsigliatiTest` 14, `NudoHardTest` 3 verdi.
- **Prova breve locale** (sandbox, JDK 25, 6 partite fino al R8, semi 2341-2346, tutte le nazioni "Pro+ (Europe 1940)", caselle dal
  profilo): 6/6 completate, 0 eccezioni, ~77 s a round. In tutte: Taranto eseguito al R1 (vittoria stimata 82-100%, con le sole forze
  del Mediterraneo 48-60%, 6-8 unita', caccia di Londra 0-2); 0 guerre alleate (USA comprese) con Neutral_True, 27-30 guerre escluse da
  `niente_neutrali` per partita, 0 attacchi alleati a neutrali; `interruttori_attivi` con i 7 in 24/24 turni alleati e impegno+assedio in
  14-16/14-16 turni dell'Asse; guerre con Neutral_Axis (Russia, USA al R1-R3) come in Hard. VC R8 Asse/Alleati 7/4, 5/6, 5/6, 6/5, 5/6, 5/6.

### Step P14 — raggio degli aerei nei propri attacchi: aeroporto +1 e portaerei come atterraggio (2026-11-23)

Vedi "Aerei nei propri attacchi (step P14)" e "Scelte di P14". File nuovi: `ai/proplus/AereiCorretti`, test `AereiCorrettiTest` (5);
autoplay `MonitorP14`, `ConfrontoP14`. Modificati: `ai/pro/ProTuning` (+3 agganci, default = Hard), `ai/pro/data/ProTerritoryManager`
(`AirTargets`), `ai/pro/ProCombatMoveAi` (1 riga), `ProPlusTuning`, `ProPlusAi`, `StrategaInterruttori` (+1), `RegistroDecisioni`;
autoplay `AutoplayRunner` (`--stratega-acceso` anche per europa1940), `AutoplayOptions`, `Riepilogo` (blocco `p14`, `stratega_acceso`
anche per europa1940), `Monitor`, `ConfrontoCompleta`; workflow `[prova14]`, `[completa]` P14, `--profilo-caselle`.
- Test locali (JDK 25 da apt): 812 test AI di game-core e autoplay, 0 falliti (golden Hard `HardPriorityGoldenTest`/
  `HardNeutralityGoldenTest`, `ProPlusGoldenTest`, `NudoHardTest`, `DiaryNeutralityTest`). `AereiCorrettiTest`: spento = Hard e nessun nome
  nel codice; bombardiere di Londra raggio 7 (Hard 6), rotta 5 fino alla zona 97, Malta a 2, il motore da' lo stesso bonus all'inizio del
  combattimento e accetta l'attacco; aeroporto danneggiato = raggio 6 (anche nel motore); caccia su portaerei che attacca una zona lontana
  da ogni terra, posto assegnato, attacco accettato dal motore, atterraggio nel non combattimento, nessun aereo senza atterraggio; portaerei
  in zona nemica mai contata, caccia senza posto tolto dall'attacco.
- Prova locale (2 partite fino al R4, configurazione 11): 0 eccezioni, 0 aerei persi, opzioni aeroporto R1 Germania 20 / Regno Unito 7.

#### Prova breve in CI (run 45236771609, commit d3ee9ac, 20/20 partite [prova14], semi 2347-2351)
Opzioni aggiunte 889 aeroporto / 662 portaerei, 16 attacchi con aerei aggiunti (14 vinti), 9 aerei atterrati sulle portaerei, 0 rifiutati
dal motore; nessun aereo perso tra quelli di P14 (17 persi in tutto, gli stessi tipi anche con l'interruttore spento). Run lunga lanciata.

#### Autoplay in CI (run 45250400331, commit fb85bad, tutto verde, 480/480 partite [completa] senza chiave, semi 2352-2471, costo API 0)
0 errori del calcolatore, 2 stalli. Tutte le nazioni "Pro+ (Europe 1940)" con le due caselle (7 interruttori alleati con taranto).

| Config (Asse, Alleati) | Valide | Asse / Alleati | Mosca <= R12 | Roma <= R16 | Taranto R1 |
|---|---|---|---|---|---|
| 00 | 120 | 43 / 77 | 33 | 63 | 120 |
| 10 | 120 | 51 / 69 | 41 | 57 | 119 |
| 01 | 120 (1 stallo) | 46 / 73 | 35 | 56 | 120 |
| 11 | 120 (1 stallo) | 44 / 75 | 39 | 45 | 120 |

- Confronti dichiarati (Fisher, soglia 0,025): **A** vittorie Asse con l'Asse acceso (10+11) 95/240 contro spento 89/240, p 0,64; **B**
  vittorie Alleate con gli Alleati accesi (01+11) 148/240 contro 146/240, p 0,93. **Nessun effetto.** Secondari: Mosca entro R12 Asse
  acceso 80 contro 68; Roma entro R16 Alleati accesi 101 contro 120 (Roma cade MENO).
- Diagnostica: opzioni aggiunte (aeroporto / portaerei) 10: 16.778 / 169, 01: 5.674 / 12.283, 11: 21.615 / 11.954; attacchi eseguiti con
  aerei aggiunti 169 (vinti 161, vittoria stimata 96%), 154 (108, 76%), 255 (213, 88%); tolti dalla revisione 2 / 6 / 25; atterraggi
  assegnati 148 (01) e 154 (11), atterrati 76 e 96, distrutti in battaglia prima 61 e 50, 0 rifiutati dal motore.
- Taranto: col solo Hard (primo piano del R1, prima della leva) un aereo di Londra sulla zona 97 in 108/240 partite con gli Alleati accesi
  (sempre uno solo).
- **Aerei persi per mancato atterraggio**: 114 (00), 115 (10), 121 (01), 109 (11), quasi tutti come senza l'interruttore (caccia britannici
  al R1 nella 97 = Taranto; bombardieri tedeschi = bombardamento di Mosca). In turni con atterraggi assegnati da P14: **20 aerei** (12 in
  01, 8 in 11), es. 01 seme 2463 R10: 5 caccia USA tornano sulla portaerei della 94 (5 atterrati), 4 distrutti a fine turno; 01 seme 2453
  R16: 2 caccia britannici assegnati alla 110 atterrati, 3 distrutti. Difetto di P14 (atteso 0), visto solo nella run lunga. Causa probabile
  NON verificata: dopo l'atterraggio un'altra leva (scorta di `sbarco_concentrato`, `norvegia_esposta`) sposta navi da guerra nel non
  combattimento senza guardare le portaerei trattenute, o il posto e' preso da altri aerei atterrati da Hard.

### Step PV1 — quattro correzioni Alleate dalla partita vera di Matteo (25/11) (2026-11-26)

Vedi "Correzioni dalla partita vera (step PV1)". File nuovi: `ai/proplus/LevePv1`, `UsaCarico`, `CapitaleOltranza`, `PonteAlleato`,
dati `proplus/strategia/pv1.json`, test `LevePv1Test` (8); autoplay `MonitorPv1`, `ConfrontoPv1`. Modificati: `ProPlusTuning`,
`ProPlusAi`, `StrategaInterruttori` (+3), `RegistroDecisioni` (tipi e motivi PV1); autoplay `Monitor`, `Riepilogo`, `ConfrontoCompleta`;
workflow `[provapv1]`, `[completa]` PV1, `[ablazionepv1]`. Nessun file in `ai/pro` toccato (Hard identica).
- Diagnosi (sola lettura, file:riga al commit a1b4adb):
  a. USA: `usa_proporzione` agisce solo nei round neutrali e nel primo di guerra (`ForzaSbarco.java:100-104`, fase vuota dal R5); dopo
     decide Hard: `ProPurchaseAi.java:261` -> `purchaseSeaAndAmphibUnits`, che per ogni zona di mare compra PRIMA difensori navali fino
     alla superiorita' locale (`ProPurchaseAi.java:2304`, con gli aerei tra le opzioni a `:2329` = portaerei + caccia, corazzate) e solo
     DOPO, con i PU rimasti, riempie i trasporti (`:2447-2492`); i trasporti vuoti tornati al porto dopo gli sbarchi di
     `sbarco_concentrato` non hanno truppe "in patria" da caricare e Hard compra flotta. La regola "coppie complete" di R6b C3 non e' nella
     configurazione "Pro+ (Europe 1940)" (impegno spento per gli Alleati).
  b. Russia: Hard marca la capitale "non tenibile" (`ProNonCombatMoveAi.java:675-676`) e la toglie dalle difese (`:784`); le unita' vanno
     al territorio tenibile di valore massimo (`moveUnitsToBestTerritories`, `:1460`, scelta a `:1546`/`:1595`). La guardia della
     capitale di Pro+ (`ProCapitalGuard`) non gira: con Ablazione NUDO `capitalGuardThreshold` e' vuoto (`ProPlusTuning.java:1150`) e
     comunque rinuncia sopra il 90% (`ProCapitalGuard.java:35`).
  c. Truppe britanniche del Quebec verso sud: nel non combattimento Hard le manda al territorio di valore massimo
     (`ProNonCombatMoveAi.java:1460`); le terre neutrali dell'America Latina hanno valore positivo (`ProTerritoryValueUtils.java:284` e
     `:356`) e `niente_neutrali` toglie solo gli ATTACCHI (`ProCombatMoveAi.java:110`, `excludesAttackTarget`), non i valori del non
     combattimento. Senza trasporti britannici in America non c'e' altra destinazione di valore. Non verificato sul log della partita di
     Matteo (salvataggio non ricevuto): ricostruito dal codice.
  d. Il motore lo permette: il carico su un trasporto alleato non controlla il proprietario del trasporto (`MoveValidator.java:786-792`
     vieta solo di muovere unita' non proprie, esclusi i trasportati), e `MoveValidator.java:1201-1203` vieta solo di scaricare nello
     stesso turno del carico (`TransportTracker.java:227`). Fasi: carico nel turno britannico, movimento del trasporto nel turno USA
     (il trasporto porta le unita' britanniche come dipendenti), scarico nel turno britannico dopo. Ordine dei turni della mappa:
     Germania, Russia, USA, Regno Unito, Italia, Francia.
- Test locali (JDK 25 da apt): test AI di game-core + autoplay verdi (golden Hard, `ProPlusGoldenTest`, `NudoHardTest`,
  `PannelloConsigliatiTest`), `LevePv1Test` 8/8. Prova locale (10 round, seme 2472, pv1 e base; 9 round seme 2473 pv1): 0 eccezioni; sul
  seme 2473 9 britannici caricati al R4, portati verso Normandy al R5-R6, sbarcati al R6; Mosca tenuta con 43-49 unita'.
- Correzione dopo la prova locale: C2 porta le truppe al porto accanto ai trasporti USA (Eastern US, zona 101), non al Quebec dove non
  arrivano mai. Dopo la prova in CI: B3 (con gli ordini della capitale la soglia "critica" di Hard e' 100: prima la difesa urgente di
  Hard spendeva quasi tutti i PU e l'ordine trovava 2 PU).

#### Prova breve in CI (run 45789911852, commit a1b4adb, 8/8 partite [provapv1], semi 2472-2475)
0 errori, 0 stalli; minuti per partita 3,1-21,4 (media 12,3). Vittorie Alleati base 1/4, pv1 3/4 (solo controllo). Leve nella
configurazione pv1: carico comprato 55 unita', Russia minacciata 17 turni con 171 unita' rientrate in capitale e 27 difese comprate, 41
britannici caricati su trasporti USA e 39 sbarcati, 63 movimenti di trasporti USA con truppe britanniche. Run lunga lanciata.

#### Autoplay in CI (run 45795948403, commit 3b8e7a7, tutto verde, 240/240 partite [completa] senza chiave, semi 2476-2595, costo API 0)
Partite 10,6 (base) e 10,7 (pv1) minuti in media, 21 round; 1 stallo (base); 0 errori. Tutte le nazioni "Pro+ (Europe 1940)" con le
due caselle; pv1 = Alleati consigliati + usa_carico + capitale_oltranza + ponte_alleato.

| Config | Valide | Asse / Alleati | Mosca <= R12 | Round medio caduta Mosca | TUV terra tedesco R8 / R12 | Trasporti USA vuoti al porto R8 / R12 | USA / UK sbarcate a partita | Normandy / Norway tenute al round dopo | UK in America R8 |
|---|---|---|---|---|---|---|---|---|---|
| base | 120 (1 stallo) | 39 / 80 | 37 | 12,1 | 358 / 338 | 6,5 / 7,9 | 187 / 74 | 241/417 / 203/289 | 8,1 |
| pv1 | 120 | 54 / 66 | 50 | 10,7 | 377 / 376 | 6,4 / 7,2 | 170 / 68 | 228/392 / 181/278 | 0,1 |

- **Confronto dichiarato** (Fisher esatto, soglia 0,05): vittorie Alleate pv1 66/120 contro base 80/120, **p 0,085**: nessun effetto
  significativo, e la direzione e' **negativa** (-12 punti).
- Mosca decide la partita: Alleati vincono 67/67 (base) e 58/58 (pv1) quando Mosca non cade, 13/53 e 8/62 quando cade. Con pv1 Mosca cade
  in 62 partite contro 53 e prima (round medio 10,7 contro 12,1); Roma cade 81 contro 99, Berlino 66 contro 84.
- Le leve agiscono (registro pv1): carico comprato 3741 unita' (31 a partita), Russia minacciata 518 turni con 5024 unita' rientrate in
  capitale, 1562 difese comprate in capitale, 20 attacchi tolti alla capitale; 1158 britannici caricati su trasporti USA, 1060 sbarcati,
  UK in America a R8 da 8,1 a 0,1. I trasporti USA vuoti al porto a R8/R12 NON calano (6,4 / 7,2 contro 6,5 / 7,9): sono quelli tornati
  dopo gli sbarchi nello stesso round, `usa_carico` riempie quelli presenti all'acquisto.

#### Ablazione in CI (run 45822515909, commit ba61db8, 120/120 partite [ablazionepv1], semi 2476-2515, costo API 0)
Ogni interruttore da solo sui primi 40 semi della run lunga; confronto con base e pv1 della run lunga sugli stessi semi (comando
`confronto` locale sulle 200 partite unite). 0 errori, 0 stalli.

| Config (40 semi) | Asse / Alleati | p contro base (Fisher) | Mosca <= R12 | Round medio caduta Mosca | TUV tedesco R8 / R12 | USA / UK sbarcate a partita |
|---|---|---|---|---|---|---|
| base | 13 / 27 | - | 10 | 12,7 | 356 / 342 | 213 / 88 |
| pv1 | 21 / 19 | 0,113 | 19 | 10,4 | 381 / 394 | 145 / 59 |
| A usa_carico | 16 / 24 | 0,642 | 15 | 11,5 | 360 / 354 | 174 / 64 |
| B capitale_oltranza | 15 / 25 | 0,815 | 13 | 10,8 | 344 / 341 | 141 / 52 |
| C ponte_alleato | 13 / 27 | 1,000 | 12 | 10,9 | 381 / 345 | 145 / 58 |

- Nessuna leva da sola cambia le vittorie in modo misurabile (A -3, B -2, C 0 su 40); pv1 sugli stessi semi -8. Con 40 semi la potenza e'
  bassa: la differenza tra "somma delle parti" e pv1 puo' essere rumore. Tutte e tre riducono gli sbarchi USA (213 -> 141-174 a partita).
- Conclusione: **le tre correzioni non si accendono nella voce "Pro+ (Europe 1940)"** (restano spente di default, fuori dal pannello).

### Scelte di PV1 (fatte da solo, con il perche' e l'alternativa scartata)

1. **C1 solo per le truppe in America, Londra esclusa**: la guarnigione che Hard calcola per Londra esiste solo dentro il suo non
   combattimento (dopo le mie mosse); toglierle unita' prima sarebbe toccare la difesa di Londra, vietato dal prompt. Scartato: la guardia
   di `PonteRegnoUnito` (100 - win% di Hard), che non e' la guarnigione di Hard.
2. **Trasporti USA con truppe britanniche fuori da Hard e mossi DOPO il non combattimento di Hard**: cosi' la scorta di Hard e' gia' al
   suo posto e la zona di arrivo si valuta con le navi che ci sono davvero. Scartato: muoverli prima (zone quasi sempre "non sicure").
3. **B1 nel combattimento: l'attacco che usa un'unita' della capitale e' tolto intero** (non solo l'unita'), per non lasciare a Hard un
   attacco indebolito con la vittoria stimata vecchia.
4. **B3: soglia "critica" 100 con gli ordini della capitale** (dopo la prova breve): senza, la difesa urgente di Hard spendeva i PU prima
   degli ordini; ora tutti i PU vanno in fanteria nella capitale.
5. **C2 verso il porto accanto ai trasporti USA** (dopo la prova locale): il Quebec non vede mai trasporti USA.
6. **Ablazione ridotta a 40 semi** per chiudere entro le 8 ore dello step (180 partite non stavano nel tempo dopo la run lunga).

### Problemi aperti di PV1
- `usa_carico` non abbassa i trasporti vuoti al porto a fine round (6-8 in entrambe le configurazioni): sono i trasporti tornati vuoti
  dopo gli sbarchi nello stesso round; il carico comprato viene usato al round dopo da Hard/`sbarco_concentrato`. La misura giusta
  sarebbe "trasporti vuoti all'inizio dell'acquisto USA": il registro ce l'ha (`trasporti_vuoti_al_porto` di PV1_CARICO_*).
- `capitale_oltranza` rientra con tutto (1500-1600 unita' in 40 partite) e Mosca cade comunque prima (10,8 contro 12,7): concentrare non
  basta contro l'assedio tedesco e lascia il resto della Russia.
- La sezione P7 del riepilogo legge anche queste partite (configurazioni con nomi lunghi): ignorarla per PV1.

### Step P15 — ponte_alleato nella casella + Russia: tenere e riprendere l'Ucraina (2026-11-26)

Vedi "Russia e Ucraina (step P15)". Inizio lavoro ~16:30 UTC.
- **Parte 1** (commit 3a9c082 + correzione be2d64c, release `proplus-latest` ripubblicata alle 17:25 UTC, run 45866234698):
  casella "Alleati consigliati" = 8 interruttori. File: `Stratega`, `ProfiloStratega`, `StrategistPanel`, `LEGGIMI.txt`, test
  `PannelloConsigliatiTest` (+4: istanze `ProPlusEuropa1940Ai` con 8 interruttori e `ponte_alleato` letto da `LevePv1.accesa`;
  salvataggio con 7 -> 8 dopo il caricamento e dopo un secondo salvataggio; profilo pf1 con casella si' -> ponte acceso;
  casella no -> spento). Primo commit rosso in locale su `CompitiTest`/`TrasportiProtettiTest` (profili senza la chiave della
  casella ricevevano il ponte): corretto prima che la release uscisse (il run del primo commit e' stato cancellato dal secondo).
- **Parte 2** (commit d2dea93): file nuovi `LeveP15`, `UcrainaContrattacco`, `UcrainaPresidio`, `p15.json`, `LeveP15Test` (8:
  dati e nessun nome nel codice, tutto spento = niente, solo la Russia, regole pure, (1) Ukraine tedesca attaccata con forze
  fuori dalla capitale, (2) attacco possibile solo con le unita' di Mosca che la scoprono oltre +10 -> rinuncia, (3) Ukraine
  tenibile -> rinforzi fino sotto il 40%, (4) non tenibile -> nessuno); autoplay `MonitorUsaPorto`, `ConfrontoP15`. Modificati:
  `ProPlusAi`, `StrategaInterruttori` (+2), `RegistroDecisioni`; autoplay `Monitor`, `Riepilogo`, `ConfrontoCompleta` (P14 non
  scritta con partite P15); workflow `[provap15]`, `[completa]` P15. Nessun file in `ai/pro`.
- Test locali (JDK 25 da apt): 856 test (AI di game-core, autoplay, pannello) verdi dopo la correzione della parte 1; golden Hard
  e `NudoHardTest` verdi. Prove locali (semi 2636 e 2637, configurazione 11, 7 e 14 round): 0 eccezioni; A 3 e 1 attacchi in
  piu' (Bessarabia, Western Ukraine, Rostov), B rinforzi al R2 (6 unita', 100% -> 34,8%), rinunce B2 al R3-R4, piazzate in
  Ukraine 6.

#### Prova breve in CI (run 45867831086, commit d2dea93, 12/12 partite [provap15], semi 2636-2638)
A: 9 attacchi in piu' eseguiti (tutti dopo il combattimento di Hard, quindi attacchi che Hard non faceva; vittoria stimata 96-97%,
tutti presi), 339 rinunciati, 28 bersagli gia' attaccati da Hard; TUV Asse ucciso stimato 48 = reale 48, TUV russo perso stimato
17 contro reale 31. B: 13 turni con spostamenti (108 unita'), 12 rinunce B2, 43 piazzate in Ukraine. Le due leve agiscono:
nessuna correzione, run lunga lanciata alle 17:58 UTC.

#### Autoplay in CI (run 45876890543, commit 8223506, tutto verde, 400/400 partite [completa] senza chiave, semi 2639-2738, costo API 0)
0 errori del calcolatore, 0 stalli. Tutte le nazioni "Pro+ (Europe 1940)" (Asse consigliato contro Alleati consigliati, 8 interruttori);
prima cifra `ucraina_contrattacco` (A), seconda `ucraina_presidio` (B). Run precedente 8938a64 annullata (portava anche `[provap15]`).

| Config | Asse / Alleati | Ucraina russa R5 / R6 | Novgorod russa R4 / R6 | Mosca <= R12 (round medio) | TUV tedesco R6 / R8 | TUV russo R6 / R8 | Asse uccise da russi R4-R6 | Reddito russo R6 |
|---|---|---|---|---|---|---|---|---|
| 00 | 41 / 59 | 53 / 32 | 69 / 8 | 29 (13,0) | 362 / 367 | 203 / 180 | 13,1 | 19,0 |
| 10 | 36 / 64 | 60 / 37 | 72 / 14 | 31 (11,6) | 354 / 360 | 190 / 172 | 14,9 | 19,2 |
| 01 | 40 / 60 | 51 / 29 | 66 / 7 | 29 (11,6) | 379 / 379 | 207 / 173 | 13,3 | 18,8 |
| 11 | 39 / 61 | 47 / 26 | 66 / 11 | 37 (11,0) | 353 / 355 | 186 / 157 | 13,5 | 18,5 |

- Confronti dichiarati (Fisher, soglia 0,025, vittorie Alleati): **A** 125/200 contro 119/200, p 0,608; **B** 121/200 contro 123/200,
  p 0,918. **Nessun effetto**: le due leve restano spente e fuori dalla casella.
- Le leve agiscono: A 196 (10) e 233 (11) attacchi in piu' (circa 2 a partita, 80 nei R4-R6), vittoria stimata 96%, bersagli presi
  183/196 e 216/233; TUV Asse ucciso stimato 1400 / reale 1309, TUV russo perso stimato 625 / reale 830 (perdite russe sottostimate del
  25-33%); 5.600-5.700 rinunce. B 183 turni con spostamenti (924 unita'), 260 rinunce B2, 335 unita' piazzate in Ukraine. Ukraine
  russa a R6 +5 punti con A, -3 con B; esercito russo R8 piu' basso con A (172 e 157 contro 180 e 173).
- **Punto 1.3** (configurazione 00, fine piazzamento USA): 0 turni con >= 10 trasporti vuoti al porto E 0 unita' di terra in
  Eastern/Central US (la terra a est non e' mai 0: mediana 15). Turni con >= 10 trasporti vuoti al porto: 796 su 2169 (98 partite su
  100, round mediano 16); PU spesi in quei turni (media): terra 37,3, aerei 12,0, trasporti 10,5, navi 10,4. Navi nuove quasi sempre
  in 101 Sea Zone (347 turni su 356 con navi nuove: 2,9 unita', 36,5 PU), con in media 1,4 navi nemiche (15,9 TUV) e 3,2 aerei
  nemici (35,1 TUV) vicini (proxy di `territoryHasLocalNavalSuperiority`, non i numeri di Hard).
- Tempo totale dello step: ~16:30 - 23:20 UTC (~6 h 50 min).

### Step P16 — Germania veloce e guerra alla Russia non prima del R3 (2026-12-09)

Vedi "Germania veloce e guerra dal R3 (step P16)". File nuovi: `ai/proplus/LeveP16`, `GermaniaVeloce`, dati
`proplus/strategia/p16.json`, test `LeveP16Test` (6); autoplay `MonitorP16`, `ConfrontoP16`. Modificati: `ai/pro/ProTuning`
(+`reviewPurchase`, default false), `ai/pro/ProPurchaseAi` (1 chiamata), `ProPlusTuning`, `ProPlusAi`, `StrategaInterruttori`
(+2), `RegistroDecisioni`, `diario/Italian`; autoplay `AutoplayOptions` (`--quota-veloce`), `AutoplayRunner`, `Monitor`,
`Riepilogo`, `ConfrontoCompleta` (P7 e P14 non scritte con partite P16); workflow `[provap16]`, `[completa]` P16.
- Test locali (JDK 25 da apt): `LeveP16Test` 6, `NudoHardTest` 3, `PannelloConsigliatiTest` 18, `:proplus-autoplay:test` verdi.
- Difetti trovati nelle prove locali e corretti: la minaccia era stimata sulla copia dell'acquisto, dove le unita' sono gia'
  partite all'attacco (Germania "100%" al R1) e dove la Francia risulta gia' conquistata ⇒ difensori del tabellone reale a
  inizio turno, solo territori gia' tedeschi.
- **CI non partita**: i push e1327d9 e 9d4378f (`[provap16]`) non hanno creato nessuna run (nessuna check suite di GitHub
  Actions sul commit; l'ultima run e' del 26/11). Stato delle Actions non leggibile dalla sandbox (proxy). La prova breve e'
  stata fatta in locale.
- **Prova breve locale** (6 partite, seme 2739, 16 round, tutte in stallo al tetto, 0 errori): quota realizzata nei turni
  senza minaccia G70 70,6-75,0, G90 90,1-100, G70R 71,4-76,9, G90R 90,1-100 (criterio >= Q-10: si'); turni con minaccia R1-R6
  G70 1, G90 4, G70R 2, G90R 3 (quasi sempre France dal R3-R4); guerra tedesca alla Russia G0 R2 e G70 R2 (tiro di Hard), GR
  R3, G70R R4, G90R R3: mai prima del R3 con l'interruttore (2 divieti tedeschi e 2-3 italiani per partita); veloci a est R6
  G0 13, G70 26, G90 33, G70R 37, G90R 22; Mosca caduta entro R10 in tutte le partite con una leva (G0 no, una partita sola:
  nessuna conclusione).
- I push e1327d9, 9d4378f, 6a9c411 non hanno creato run: Actions del fork disattivate, riattivate da Matteo il 9/12.

#### Autoplay in CI (run 48281107270, commit 8daa9f2, 599/600 partite [completa] senza chiave, semi 2739-2838, 16 round, costo API 0)
1 errore del calcolatore ("Can't calculate while operation is still running!", G70R seme 2788, dopo 28 s). Tetto 16 round:
60-78% delle partite in stallo, quindi "vittorie Asse" = Asse vince entro R16 (non confrontabile con le run fino alla vittoria).

| Config | Asse vince <= R16 | p vs G0 | Stalli | Mosca <= R10 | Leningrado / Mosca round medio (cadute) | Tedeschi a est R4/R6 (veloci) | Russi R6 | Berlino/W.Germ./Parigi perse <= R10 | TUV ted. R6 | Reddito ted. R3-R6 | Quota R1-R6 | Turni minaccia | Guerra (round medio) |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| G0 | 10/100 | - | 77 | 22 | 4,7 (98) / 11,1 (49) | 44,0/55,1 (9,5/12,2) | 53,5 | 1/36/31 | 365 | 44,5 | - | 0 | 1,9 |
| G70 | 16/100 | 0,293 | 74 | 37 | 4,3 (100) / 10,6 (67) | 46,6/51,4 (23,9/26,0) | 50,5 | 3/48/30 | 360 | 46,8 | 73,5 | 255 | 1,8 |
| G90 | 25/100 | **0,009** | 62 | 42 | 4,2 (99) / 9,7 (71) | 50,8/52,0 (28,1/28,2) | 48,8 | 3/42/29 | 363 | 47,6 | 94,6 | 267 | 1,8 |
| GR | 12/100 | 0,822 | 78 | 18 | 5,5 (98) / 11,0 (42) | 42,6/62,3 (5,9/12,2) | 60,1 | 3/25/25 | 395 | 44,4 | - | 0 | 3,1 |
| G70R | 17/99 | 0,153 | 72 | 36 | 5,0 (97) / 10,0 (60) | 49,8/58,8 (25,0/29,7) | 54,1 | 2/36/29 | 386 | 45,9 | 73,4 | 249 | 3,0 |
| G90R | 29/100 | **0,001** | 60 | 42 | 5,1 (99) / 9,5 (66) | 47,2/57,9 (25,4/31,7) | 53,5 | 3/30/22 | 383 | 46,2 | 94,9 | 265 | 3,2 |

- Quota veloce realizzata senza minaccia R1-R6: G70 71,0-75,7, G90 91,0-100, G70R 71,3-76,4, G90R 91,1-100 (criterio >= Q-10: si').
  Turni con minaccia per round crescono da 0 (R1) a 80-94 su 100 (R5-R6): dal R5 la quota e' sospesa nella maggior parte delle partite.
- Guerra: con guerra_russia_r3 0 dichiarazioni tedesche prima del R3 (R3 85-95, R4 4-15), 0 decadute, 1 dichiarata dalla Russia (G90R);
  senza, Germania R1 37-39 e R2 35-45 partite (tiro di Hard), Italia prima della Germania 3-9.
- G90 e G90R sotto la soglia 0,01; G70, GR, G70R no. Mosca <= R10 22 -> 36-42 con la quota; GR da solo nessun effetto sulle vittorie
  (piu' TUV tedesco R6: 395 contro 365, meno Leningrado presto: round 5,5 contro 4,7).

### Scelte di P15 (fatte da solo, con il perche' e l'alternativa scartata)

1. **A dopo il combattimento di Hard**: nessun attacco di Hard cancellato; A usa solo le unita' che Hard non ha mosso. Scartato: un peso
   nella priorita' di Hard (lezione di P7: un peso non porta truppe).
2. **Riferimento di Mosca = vittoria tedesca attuale + 10 punti**: spesso il riferimento e' gia' 100% e A2 non limita nulla.
3. **B solo se il presidio tiene (B2)**: rinforzi che non portano Ukraine sotto il 40% non partono (la lezione di `capitale_oltranza`).
4. **`ponte_alleato` nella casella solo per i profili con la casella salvata accesa** (pf1 esplicito): i profili senza la chiave restano
   come prima, perche' molti test usano profili con interruttori singoli.

### Problemi aperti di P15
- Le perdite russe di A sono sottostimate (stimato 625, reale 830): il calcolatore conta la media, i contrattacchi tedeschi non sono
  nella stima.
- Il punto 1.3 come formulato (0 terra a est) non si verifica mai in autoplay: i trasporti vuoti al porto (>= 10 nel 37% dei turni) ci
  sono, ma con 15 unita' di terra a est. La partita vera di Matteo puo' essere diversa (piu' sbarchi riusciti).

### Step P16b — Asse consigliato a quattro interruttori e conferma a partita lunga (2026-12-09)

Vedi "Asse consigliato a quattro interruttori e conferma a partita lunga (step P16b)". Casella "Asse consigliato" = impegno + assedio +
germania_veloce (quota 90) + guerra_russia_r3 (commit d1629bb, release `proplus-latest` 9/12 17:30 UTC, build 2026-12.16.16089). Run
`[completa]` con configurazioni ESPLICITE (non la casella), test `PannelloConsigliatiTest.theAutoplayConfigurationsOfP16bAreExplicit`.

#### Autoplay in CI (run 48362625604, commit f5546a4, 450/450 partite [completa] senza chiave, semi 2839-2988, fino alla vittoria, costo API 0)
Primo tentativo: `build` fallito su `DiaryNeutralityTest` (instabile noto) ⇒ "re-run failed jobs", poi tutto verde. 0 errori del
calcolatore, 0 rigiochi, 2 stalli (G90). Tetto 60 round / 120 minuti a partita. Contro gli Alleati consigliati (8 interruttori).

| Config | Asse / Alleati | p vs G0 | Asse entro R16 | Round medio vittoria Asse | Mosca <= R10 / <= R14 | Roma cade (round) | Berlino cade (round) | Stalli |
|---|---|---|---|---|---|---|---|---|
| G0 impegno+assedio | 61 / 89 | - | 21 | 22,1 | 32 / 62 | 100 (15,0) | 91 (17,8) | 0 |
| G90 + germania_veloce Q90 | 77 / 71 | 0,082 | 33 | 19,3 | 51 / 85 | 88 (14,8) | 73 (17,8) | 2 |
| G90R + guerra_russia_r3 | 94 / 56 | **< 0,001** | 43 | 18,8 | 60 / 94 | 69 (14,1) | 57 (17,9) | 0 |

- G90R contro G90 (descrittivo): 94 contro 77, p 0,062. G90 da sola NON passa la soglia 0,025 a partita lunga (a 16 round in P16 si',
  p 0,009); G90R si' (+33 vittorie su 150). La casella "Asse consigliato" (= G90R) e' confermata.
- Quota veloce realizzata senza minaccia 91-100% (R1-R6); guerra_russia_r3: 0 guerre tedesche prima del R3 (R3 138, R4 12).

### Step FIX NON COMBATTENTI SOLI — contraeree mai sole dove il nemico puo' attaccare (2026-12-12)

Segnalazione di Matteo (partita vera 12/12, salvataggio sul suo Desktop, R9): 3 contraeree italiane sole in Belarus accanto
alle armate russe; al R8 1 contraerea italiana sola persa a Smolensk. La storia del salvataggio mostra contraeree mosse da sole
in prima linea da Germania, Italia e Russia (es. R5 Italia 4 AA Eastern Poland -> Belarus, R7 3 AA Smolensk -> Belarus).
- Diagnosi: in Europe 1940 `aaGun` NON e' infrastruttura (`isInfrastructure` commentato nell'XML) e ha difesa 0, quindi Hard
  la muove come ogni unita' di terra. (1) `ProNonCombatMoveAi.moveOneDefenderToLandTerritoriesBorderingEnemy`: ordina per
  meno opzioni di movimento (AA movimento 1 = prima) e accetta costo <= produzione + 3 (AA costa 5) => la AA diventa
  l'"unico difensore" dei territori di frontiera. (2) `moveUnitsToBestTerritories` porta le unita' ai territori di valore
  massimo (la frontiera). La regola di Hard sulle AA in `moveInfraUnits` vale solo per le AA infrastruttura (non questa mappa).
- Correzione (solo Pro+, dietro hook): `ProNonCombatantGuard` + `ProTuning.protectsNonCombatants` (default false).
  "Non combattente" = unita' propria di terra, non infrastruttura, difesa 0. Con l'hook acceso: escluse come unico difensore
  di frontiera; dopo tutte le assegnazioni (prima di `doMove`) ogni non combattente che finirebbe in un territorio raggiungibile
  da un attacco nemico con unita' di terra, senza unita' capaci di combattere (non infrastruttura, non navali, difesa > 0) o
  in un territorio che Hard giudica non tenibile (fabbriche escluse, come la regola AA di Hard), va nel territorio
  raggiungibile (mossa validata) di valore massimo sicuro: nessun attacco di terra possibile, oppure difensori veri e tenibile;
  valore dimezzato se c'e' gia' una AA. Nessun territorio sicuro: resta dove l'ha messa Hard.
- Attivazione: interruttore `non_combattenti_al_sicuro` ACCESO di default, per tutte le nazioni di "Pro+ (Europe 1940)" e
  "Pro+ Stratega LLM" (passa da `LeveP13.accesa`: anche con Pro+ nudo); spegnibile con `--stratega-spento`. "Hard" e
  "Pro+ (AI)" semplice invariate. ATTENZIONE: cambia la linea di base delle prossime run autoplay (tutte le configurazioni).
- Diario: riga "Unita' non combattenti (contraeree) tolte da territori dove sarebbero rimaste sole..." + evento JSON
  `non_combattenti_al_sicuro`.
- Test: `NonCombattentiAlSicuroTest` (7 + 1 riproduzione attiva solo con `PROPLUS_SALVATAGGIO`=.tsvg e
  `PROPLUS_SALVATAGGIO_NAZIONI`), `NudoHardTest` (la terza prova ammette `protectsNonCombatants: true vs false`).
- Riproduzione sul salvataggio di Matteo (R9, non combattimento simulato dalla posizione salvata, 3 ripetizioni, AA "sole" =
  nessuna unita' che combatte nel territorio finale e unita' nemiche di terra entro 2 territori): Germania interruttore spento
  `Baltic States 1 AA, Romania 1 AA` (3/3). Il caso "acceso" NON e' stato misurato sul R9: nel frattempo Matteo ha sovrascritto il
  salvataggio sul Desktop (ora R14, 18:09): al R14 nessuna AA sola ne' per la Germania ne' per l'Italia, con e senza fix
  (posizione non discriminante). Il test ora ricarica il salvataggio a ogni ripetizione.
- Ambiente locale (PC di Matteo, sessione Claude Code): JDK Temurin 25.0.5 scaricato in `C:\Users\matte\.jdks`, repo clonato in
  `C:\Users\matte\progetti\triplea-src`.

### Step ALLEATI FORTI — casella "Alleati forti": bombardamento della Germania e fortezza di Leningrado (2026-12-13)

Origine: partita vera di Matteo del 12/12 (Alleati umani contro Asse consigliato G90R, Berlino presa al R14; analisi in
`/mnt/project-files/analisi-partita-vera-12dic.md`). Tre cose fatte da Matteo: stack russo a Novgorod R5 (34 difensori),
USA in Norvegia R5 e sbarchi continui, bombardamenti strategici su Germany/Western Germany dal R5 (~210 PU di riparazioni).
- Casella "Alleati forti" = `Stratega.ALLEATI_FORTI` = gli 8 Alleati consigliati + `bombardamento_germania` +
  `leningrado_fortezza`. Accesa vale al posto di "Alleati consigliati". Spenta di default; "Alleati consigliati" invariata.
- Interruttori esistenti valutati: gia' dentro (consigliati) norvegia_presto, norvegia_esposta, ponte_alleato. Esclusi:
  usa_pronti (P4 nessun effetto, 20/40 contro 17/40; superata da usa_proporzione), usa_carico (ablazione PV1 -3 su 40, sbarchi
  USA 213 -> 174), russia_fronte (P4 nessun effetto, 17/40; il contrattacco si sovrappone a leningrado_fortezza).
- `bombardamento_germania` (USA e Regno Unito, dati in `alleati-forti.json`): dal R3 ordine obbligatorio di bombardieri fino a
  4 (USA) / 3 (UK), al massimo 2 per turno, nella fabbrica indicata; dal R5, in guerra, i bombardieri sono tolti dagli attacchi
  di Hard e fanno incursioni su Western Germany e Germany (ripartiti sul danno ancora possibile, 5,5 medio, minimo 3), con
  scorta di caccia liberi fino al numero di intercettori; bersaglio saltato se gli intercettori superano bombardieri + scorta.
  Dal R4 i bombardieri fuori portata volano alla base alleata sicura (vittoria nemica < 30%) da cui arrivano a piu' bersagli.
- `leningrado_fortezza` (Russia): R1-R5 le unita' di terra entro 3 territori (capitale esclusa) vanno a Novgorod o si
  avvicinano, fanteria e artiglieria piazzate li' fino alla capacita' della fabbrica; le unita' della fortezza sono tolte dagli
  attacchi di Hard. In guerra con la Germania, dopo Hard: contrattacco sugli stack dell'Asse isolati (sostegno vicino <= 1x il
  TUV dello stack) entro 2 territori, regole di P15 (`LeveP15.esegue`: vittoria >= 60%, rapporto TUV 1,3).
- Partita locale (seme 2989, 7 round, F1 contro G90R): Novgorod 17/24/37/40/43 unita' R1-R5; incursioni USA 2 + UK 2 per round
  dal R5 (danni 4-16 per incursione); primo sbarco USA di 8 unita' in Morocco al R5; contrattacco eseguito al R7.
- Test: `LeveAlleatiFortiTest` (dati, tutto spento = niente, casella, regole pure), `StrategistPanelTest` (terza casella).
- Calibrazione. CI `[provaforti]` (run 49151059222, versione SENZA ritirata, 10+10 partite complete): vittorie Asse F1 7/10 =
  F0 7/10; Mosca <= R10 F1 7/10 contro F0 4/10; Novgorod >= 30 a R4-R5 10/10 contro 0/10; riparazioni tedesche <= R14
  185 contro 26 PU; Norvegia alleata <= R5 5/10 (F0 6/10, obiettivo NON raggiunto, leva esistente non toccata); sbarco USA
  >= 6 <= R6 10/10. Contatore incursioni del monitor a 0 per un errore (il tipo della battaglia e' il `toString` Lombok
  "IBattle.BattleType.BOMBING_RAID(...)"): corretto con `contains`. Locale (semi 2990-2992, 10 round): la Germania attacca
  Novgorod al R5 con 52-74 unita' (vittoria stimata 100% al turno russo R4), TUV russo R5 ~180 contro ~350 di F0.
  Correzione: `soglia_ritirata_pct` 70 (dati): con la vittoria nemica stimata >= soglia al turno russo la fortezza e'
  lasciata a Hard per quel turno (niente raccolta, trattenute, piazzamento; riga `FORTI_FORTEZZA_RITIRATA`). Dopo la
  correzione (locale, 3+3 partite): Mosca cade comunque presto in 2/3 (F0 1/3): campione minimo, decide la run lunga.
- Misura: `[provaforti]` = F1 e F0 x semi 2989-2998; `[completa]` = F0, F1, F2 x semi 2999-3148 (450 partite) contro Asse
  G90R esplicito, fino alla vittoria (tetto 60 round). F2 = Alleati consigliati + solo `bombardamento_germania` (F1 - F2 =
  la fortezza). Riferimento P16b G90R: 94/150 vittorie Asse (prima del fix non combattenti: il confronto vero e' con F0).
- Risultato run 49155644192 (commit 6328f22, semi 2999-3148, 150 partite per configurazione, Asse G90R): vittorie Asse
  F0 89 (59%), F1 87 (58%, p 0,91 contro F0), F2 76 (51%, p 0,16); Mosca <= R14 61% / 68% / 56%; Berlino caduta 61 / 62
  / 75. La casella "Alleati forti" NON indebolisce l'Asse; la fortezza peggiora (F1 - F2 = +11 vittorie Asse, Mosca prima).
  Bombardamento: 3,0 incursioni/round R5-R10, riparazioni tedesche <= R14 ~185 PU (F0 20). Norvegia alleata <= R5 55-64%;
  sbarco USA >= 6 <= R6 93-99%. Sbarchi USA (tutte le config): primo al R4-R5 (mediana R4), di solito Morocco (~80/150),
  poi Normandy Bordeaux/Algeria; R4-R8 Morocco, Normandy Bordeaux, Southern France, Holland Belgium; ~16-18 sbarchi a
  partita, mediana 6-8 unita'. Norvegia: sbarchi quasi tutti britannici (dal R1, ~2 a partita = presa e persa), USA ~0,3.
- Conferma (14/12, scelta di Matteo: tenere i bombardamenti): `[completa]` = solo F0 e F2 x semi 3149-3298 (300 partite).
  Run 49254264148 (commit b4687f4): vittorie Asse F0 95/150, F2 73/150 (Fisher p 0,014); Mosca <= R10 45% vs 33%, <= R14
  65% vs 51%; Berlino caduta 55 vs 77; riparazioni tedesche <= R14 ~191 PU (F2). Cumulato con 49155644192: F0 184/300, F2
  149/300, p ~0,005 => bombardamento CONFERMATO.
- Decisione (14/12, proposta senza obiezioni di Matteo): `bombardamento_germania` entra in `Stratega.ALLEATI_CONSIGLIATI`
  (ora 9). La casella "Alleati forti" esce dal pannello e `ProPlusEuropa1940Ai` ignora `alleatiForti` del profilo (niente
  fortezza per chi l'aveva spuntata); `ALLEATI_FORTI` = consigliati + `leningrado_fortezza`, solo per l'autoplay
  (`--profilo-caselle Allies=forti`). ATTENZIONE confronti: da qui `Allies=si` include gia' il bombardamento, quindi
  `ConfrontoForti` etichetta "F0" una config che e' di fatto F2; il vecchio F0 (senza bombardamento) non e' piu' ottenibile
  con la casella (serve una lista esplicita senza la leva).
- Dal 14/12 (step RETE DI SBARCHI) `[completa]` = F2, R25, R33, R50 x semi 3299-3398 (400 partite). Prossimo seme libero 3399.
- Dal 15/12 (correzioni della rete) `[completa]` = F2 contro R50 x semi 3399-3598 (400 partite). Prossimo seme libero 3599.
- CI (fix non combattenti, nota dell'altro lavoro): run 49146066318 (commit 53c8f1f) fallita al passo "Run tests" (log non leggibile senza accesso; in locale verdi
  `:ai`, `:game-headed`, `:proplus-autoplay` e 776/777 test AI di game-core: l'unico fallito, `HardNeutralityGoldenTest`, e'
  un confronto di fine riga CRLF solo su Windows). Run 49151059222 (commit 68533aa di un altro lavoro, che contiene questo fix)
  verde: release `proplus-latest` pubblicata 13/12 19:19 UTC.

### Step RETE DI SBARCHI — imprinting di rete, successione e rinforzo per gli sbarchi USA (2026-12-14)

Origine: Matteo (14/12): "non vado diretto sul punto col massimo punteggio, costruisco intorno una rete di territori che
poi convergono sul bersaglio, cosi' la presa e' stabile"; esempio della sua partita: Francia del Sud, poi Normandia, Parigi
solo quando arrivavano forze da piu' parti. Niente hard-coding: tutto misurato dalla mappa.
- Interruttore `rete_sbarchi` (spento, in nessuna casella), sopra `sbarco_concentrato` (solo USA, `nazioni` nei dati;
  rinforzo = Regno Unito, che muove subito dopo e rinforza gia' con `ponte_concentrato`).
- Bersaglio importante = fabbrica, capitale o citta' della vittoria (`TerritoryAttachment`, unita' che producono). Presa =
  carico che arriva + truppe USA nei territori confinanti (non capitali, non importanti) che attaccano insieme
  (`convergi`) >= `soglia_vittoria` di P6 (70). Tenuta = `PonteConcentrato.contrattacco` (miglior attacco di UNA nazione
  in guerra, stima di Hard) contro superstiti medi + rinforzi britannici stimati (`rinforzi`: unita' confinanti, carico
  dei trasporti carichi entro 2 zone, 2 unita' da una costa britannica per trasporto vuoto entro 2 zone) <= soglia di
  tenuta (25/33/50). Vince e tiene = `PRESA_STABILE`; vince e non tiene = `RINVIO` (registrato), salvo stallo.
- Bersaglio minore = nodo se vince, ha valore di rete > 0 (somma del valore di Hard dei bersagli importanti entro
  `distanza_rete` 2 via terra, peso 0,5 a distanza 2) e si tiene da solo (ripresa <= 50) o lo scambio e' positivo
  (logoramento). Ordine: prese stabili (valore), prese per stallo, nodi (valore di rete + valore).
- Stallo: misura della rete = TUV di terra USA+UK che arrivano in un movimento sui bersagli importanti (vicini: tutto;
  a 2: solo chi si muove di 2, peso 0,5); sotto il +5% per 2 round (dopo che e' > 0) = stallo => si colpisce il
  bersaglio importante che si prende anche se non tiene.
- Dopo l'attesa: niente bersagli importanti non sicuri e niente scambi negativi; dopo `attesa_massima` 3 round torna la
  regola di P6. Raduno: zone ordinate per valore di rete (valore + bersagli importanti vicini), poi la vicinanza; la
  soglia di minaccia del raduno resta 40.
- Partita locale (seme 3299, R33 contro Asse G90R, 10 round): R4 raduno in 119 SZ (prima: Gibilterra), R5 Normandy
  Bordeaux con 14 unita' (presa stabile, ripresa stimata 0%), ancora alleata al R6. Una partita NON e' una misura.
- Misura: `[completa]` = F2 (base, Alleati consigliati + bombardamento_germania) e R25/R33/R50 (F2 + rete_sbarchi) x semi
  3299-3398 = 400 partite contro Asse G90R, fino alla vittoria. Confronto R - F2 = effetto della rete. La conferma F0/F2
  e' nella run 49254264148.
- Risultato (run 49300996765, commit f42b5b6, 400 partite valide): vittorie Asse F2 52/100, R25 52 (p 1,0), R33 48
  (p 0,67), R50 46 (p 0,48); R33+R50 94/200 contro 52/100, p 0,46: NESSUN effetto netto. La rete fa quello che deve:
  prese importanti USA ancora alleate un round dopo 45% (F2) -> 61/68/69% (R33 contro F2 p<1e-14); sbarchi USA al nord
  6,8 -> 7,7 (R25/R33); Norvegia alleata entro R5 51% -> 60-65%; primo sbarco USA >= 6 entro R6 93% -> 79-86%. Trasporti
  USA persi nel turno nemico dopo gli sbarchi: F2 10,3, R 6,6-7,6 a partita (circa uno per sbarco).

### Correzioni della rete (2026-12-15)

Origine: Matteo rifa' la misura a R50 (tenuta 50%: un bersaglio importante si prende solo se l'Asse lo riprende meno di
una volta su due); prima si correggono i due punti deboli del report: trasporti esposti e Regno Unito solo rinforzo.
- Trasporti (solo con la rete): zona di scarico = la MENO minacciata tra quelle raggiungibili accanto al bersaglio
  (`zoneRaggiungibili`, `Minacce`: TUV dell'attacco nemico realistico di Hard, poi la rotta piu' corta;
  `raggiunge(..., pericolo)`); prima dello sbarco `Rischio.nemica` = vittoria nemica contro i trasporti nella peggiore
  zona di scarico, con tutta la scorta che la raggiunge; oltre `soglia_esposizione` 50 la presa stabile o il nodo diventa
  `ESPOSTA` (registro `RETE_ESPOSTA`, non si sbarca); la presa per stallo (via d'uscita) non e' toccata; nel non combattimento la scorta va tutta se
  la minima non basta (`scorta(..., rete)`). Rientro in zona sicura dopo lo scarico: impossibile per regola (lo scarico
  azzera il movimento del trasporto, `MovePerformer.markTransportsMovement`).
- Regno Unito: `nazioni` = Americans + British; `ReteSbarchi.attiva` non passa piu' da `SbarcoConcentrato.attivo`
  (interruttori sbarco_concentrato + rete_sbarchi dell'alleanza) e `SbarcoConcentrato.attivo` e' vero anche per le nazioni
  della rete: il Regno Unito usa tutta la macchina di P6 (trasporti carichi, basi non capitali, raduno, regole della
  rete) per costruire nodi; nessun rinforzo dopo di lui; `ponte_concentrato` resta.
- Registro: `SEGUITO_SBARCO` ha `esito_rete`; autoplay `ConfrontoForti` blocco `forti.seguito` e tabella "correzioni del
  15/12" (prese stabili / per stallo / nodi / senza rete con le tenute, trasporti persi, sbarchi UK).
- Misura: `[completa]` = F2 (base: `Allies=si`, che dal 788f946 include il bombardamento) contro R50 x semi 3399-3598
  (200 partite per configurazione). Prossimo seme libero 3599.
- Risultato (run 49525386169, commit 70c0a9b, 400 partite valide): vittorie Asse F2 100/200, R50 105/200 (p 0,69):
  NESSUN effetto netto, come nella prima misura. Trasporti persi nel turno nemico dopo gli sbarchi: USA 10,9 -> 3,3 a
  partita (UK 2,1); trasporti USA persi in tutta la partita 13,7 -> 9,5. Prese importanti USA: stabili 468 (tenute 94%),
  per stallo 563 (tenute 28%), nodi 526 (52%); F2 senza rete 48%. Regno Unito: 1188 sbarchi seguiti (stabili 74, 100%;
  stallo 558, 44%; nodi 320, 60%). Costo: primo sbarco USA >= 6 entro R6 92% -> 68%, Norvegia alleata entro R5 57% -> 42%.
  Lettura: la rete protegge i trasporti e rende stabili le prese che sceglie, ma arriva piu' tardi e la via d'uscita per
  stallo e' frequente e perdente; sulle vittorie non cambia nulla in 600 partite (due run).

### Rete negli Alleati consigliati (2026-12-16)

- Analisi dello stallo (run 49525386169, R50): lo stallo e' soprattutto un difetto della misura. Il massimo storico non
  scende mai: USA mediana 35 TUV al R6, UK 13 al R4; il picco dura un solo round in circa 2 partite su 3; quando scatta lo
  stallo la misura e' 0 in circa meta' dei casi. Picchi USA poi crollati (133/194): 78 non da sbarchi della rete, 23
  bersaglio preso (esce dalla misura), 18 sbarco del picco ripreso, 14 truppe spostate. Cause reali prima dello stallo
  (USA): misura che cala dopo gli sbarchi 83 round, nessun candidato al 70% con valore di rete 70, esposizione 33, solo
  rinvii 26.
- Catena di rinforzo: NON c'e' (il codice sceglie lo sbarco migliore turno per turno, senza memoria del settore; la rete
  non tocca gli acquisti). USA: circa 54 unita' sbarcate in 5 round su 12; serie piu' lunga di round consecutivi sullo
  stesso settore mediana 2-3 (come la base); trasporti USA fermi 21 su 23 al R12 (base 17 su 19); ordini del piano 31%
  dei PU USA, 17% UK; 27-42% delle unita' di terra USA ancora in patria.
- 16/12 Matteo: rete in produzione. `RETE_SBARCHI` aggiunto a `ALLEATI_CONSIGLIATI` (quindi anche ad `ALLEATI_FORTI`),
  `soglia_tenuta` del dato 33 -> 50. Effetto: la casella "Alleati consigliati" di "Pro+ (Europe 1940)" accende la rete;
  in autoplay `Allies=si` ora include la rete (la base senza rete richiede la lista esplicita). Hard e Pro+ nudo
  invariati. Prossimo: correzione della misura dello stallo / step "catena" (settore tenuto, spola, acquisti sui trasporti).

### Step DIFESA AEREA — riparazioni misurate, caccia intercettori, niente neutrali sull'Asse (2026-12-16)

Origine: partita vera del 12/12 (`/mnt/project-files/analisi-partita-vera-12dic.md`): Germania ~210 PU di riparazioni R6-R14
(R12: 40 su 44 PU, poi 1 artiglieria), zero caccia comprati; Italia e Germania attaccano Svizzera e Spagna. Scelta di
Matteo (16/12): misurare con l'autoplay riparazioni e caccia su Asse e Alleati, niente_neutrali sull'Asse; in produzione
solo cio' che non peggiora il proprio lato.
- `riparazioni_misurate` (`DifesaAerea.piano`, regola pura): invece di riparare tutto (Hard), il minimo su TUTTE le
  fabbriche della nazione insieme perche' capacita' totale >= unita' comprabili coi PU restanti (costo minimo di
  un'unita' di terra) + 1 di margine; 1 punto = 1 PU = 1 posto; prima i punti che ridanno capacita' subito (fabbrica col
  danno oltre la produzione per ultima). Caso 12/12 (44 PU, due fabbriche 20/10): 19 punti su una fabbrica invece di 40.
  Diverso da C3 di `russia_fronte` (P4), che guarda una fabbrica alla volta. Piano calcolato al primo `repairDamage` del
  turno (cache per dati/nazione/round).
- `caccia_intercettori`: (1) DECOLLO (`selectUnitsQuery`, chiamato da `AirBattle` per le incursioni): tutti gli
  intercettori ammessi se guadagno atteso (colpi nostri sui piu' economici dell'attacco + 3,5 PU di danno evitato per
  bombardiere abbattuto) >= perdita attesa (colpi loro sui nostri caccia), altrimenti nessuno. (2) Fabbrica minacciata =
  fabbrica propria danneggiabile GIA' BOMBARDATA da un nemico in guerra negli ultimi `round_incursioni` (2) round (dai
  `BattleRecords`, campi privati letti per riflessione) e con >= 2 bombardieri nemici entro il loro movimento (la
  seconda partita locale, col solo raggio, comprava caccia dal R1 per Francia, Italia del Nord, Quebec, Stati Uniti...); caccia voluti =
  min(4, ceil(0,5 x bombardieri)). (3) Acquisto: caccia obbligatori (max 2 per turno) piazzati nella fabbrica col
  deficit maggiore. (4) Non combattimento prima di Hard: i caccia gia' li' restano fino al numero voluto, i mancanti
  arrivano dai caccia propri su terra che ci arrivano (piu' vicini prima); tenuti anche fuori dagli attacchi di Hard.
- Nota: `RegistroDecisioni` ha liste chiuse di tipi e motivi (`TIPI`, `MOTIVI`): un tipo nuovo non registrato viene
  scartato in silenzio (la prima partita locale non aveva righe per questo).
- Test: `DifesaAereaTest` (dati, regole pure, su Global 1940 nessuna fabbrica minacciata senza incursioni), `IndicazioniP7Test` (Asse: Spagna e
  Svizzera escluse, Finlandia e Bulgaria no).
- Misura: `[completa]` = 8 configurazioni x semi 3599-3698 (800 partite, fino alla vittoria, tetto 60 round): B0 base (Asse
  G90R esplicito / `Allies=si` = consigliati con bombardamento e rete R50 dal 93fe298), AR/AC/AN = Asse + un interruttore,
  A3 = Asse + tutti e tre, LR/LC = Alleati + un interruttore, L2 = Alleati + entrambi. Prossimo seme libero 3699.
- RISULTATI run 49766535033 (commit c3cd3a2, 800 partite tutte completate, vittorie dell'Asse su 100, Fisher contro B0):
  B0 43; AR 56 (p 0,09), AC 58 (p 0,047), AN 56 (p 0,09), A3 78 (p < 0,001); LR 47 (p 0,67), LC 43 (p 1), L2 45 (p 0,89).
  Asse: ogni interruttore da solo +13/+15 punti, insieme +35 (effetto molto forte). Alleati: nessun effetto misurabile
  (LR -4, LC 0, L2 -2 punti per gli Alleati, rumore). Germania (AR): riparati 16.032 punti su 34.113 di danno in 100
  partite (47%). Ristretto da Matteo a "in produzione cio' che non peggiora": tutti e tre nell'Asse consigliato,
  riparazioni e caccia negli Alleati consigliati (L2, -2 punti non significativo).
- Bug di misura trovato nei risultati: l'ordine dei caccia era registrato sui dati della COPIA dell'acquisto, che ha una
  sua cartella del diario: nelle partite con caccia_intercettori il riepilogo leggeva la cartella sbagliata (1 riga).
  Corretto: la riga aspetta `DifesaAerea.registraAcquisto` sul gioco vero (in `ProPlusAi.purchase`, come
  `BombardamentoGermania.registraAcquisto`). Le vittorie non dipendono dal registro.
- PRODUZIONE (16/12, secondo commit): `Stratega.ASSE_CONSIGLIATO` = impegno, assedio, germania_veloce, guerra_russia_r3,
  riparazioni_misurate, caccia_intercettori, niente_neutrali; `ALLEATI_CONSIGLIATI` = le 10 + riparazioni_misurate,
  caccia_intercettori (12). Profilo: chiavi `difesa_aerea_asse`, `difesa_aerea_alleati` (accese con la casella; un
  profilo PF1 salvato con la casella accesa le riceve al caricamento), lette da `Stratega.interruttoriDelProfilo`. Testi
  delle due caselle aggiornati. Da qui `Allies=si` dell'autoplay include la difesa aerea; l'Asse resta esplicito.
### Step CATENA DI SBARCHI — settore memorizzato, inerzia, spola e acquisti sui trasporti (2026-12-17)

Origine: analisi 16/12 della rete R50 (nessuna catena: sbarco scelto turno per turno, 9/10 trasporti USA fermi al R12,
27-42% delle truppe USA in patria, stallo dovuto alla misura). Approvato da Matteo il 17/12, test completo con due varianti.
- Settore = ancora (bersaglio importante di `ReteSbarchi` con zone di mare) + terre entro `distanza_settore` (2) via terra.
  Scelto dall'AI, mai fisso: punteggio = valore di raduno (`ReteSbarchi.valoreRaduno`) x debolezza dell'Asse (nostra forza /
  (nostra + Asse) nell'area, nostra minima 10) / (1 + distanza dalla base piu' vicina). Base = costa di USA/UK, sua dall'inizio,
  senza nemici confinanti. Uno stato per alleanza: USA e UK nello stesso settore (USA copre, UK sbarca).
- Inerzia (`CatenaSbarchi.scegli`, regola pura): si cambia solo se il migliore > attuale x (1 + bonus); bonus = base + 10%
  per nodo tenuto (territorio nemico d'origine ora alleato nell'area), tetto 60%; durata minima nel settore. Leggera = +20%/2
  round, forte (`catena_forte`) = +40%/4 round. Uscite forzate: base persa, ancora presa (diventa alleata), settore chiuso
  dopo 2 tentativi falliti di fila (escluso dai punteggi), EMERGENZA (capitale o VC di USA/UK con contrattacco Asse >= 50%:
  salta solo la durata minima, il bonus resta).
- Tentativi (valutati una volta per round, all'inizio): sbarco del round prima ripreso dall'Asse = fallito; forza in portata
  del settore senza sbarco (`CATENA_VUOTO`) = fallito; sbarco tenuto = riuscito (azzera). Stallo della rete = falliti >= 1
  (invece del massimo storico, che non decade). Nessun conteggio senza settore (USA non in guerra: decide il Regno Unito).
- Spola (non combattimento, dopo il raduno): trasporti vuoti con movimento ai porti (costa alleata senza nemici confinanti con
  truppe proprie caricabili), carico con `MoveDescription`; capitali e fabbriche minacciate tengono meta' delle truppe finche'
  il nemico vincerebbe; trasporti non usati tornano verso i porti (entro `raggio_spola`).
- Acquisti (indicazioni, non obblighi di Hard): con piu' truppe ai porti che posto, fino a 2 trasporti; altrimenti fino a 8
  unita' di terra (`ForzaSbarco.riempi`) finche' le truppe ai porti arrivano al posto per ciclo (andata e ritorno). Tetto 60%
  dei PU, dopo gli altri obbligatori.
- Due partite locali (seme 3699, 9 round): settore scelto dal UK al R1 (Western Germany), chiuso al R4 dopo due tentativi,
  poi France tenuta 5 round, poi di nuovo Western Germany; spola 7-9 trasporti USA caricati per round dal R7; truppe USA in
  patria ancora 13-21. EMERGENZA quasi ogni round (Egitto a rischio): toglie la durata minima. Raggio 2 = settore largo (da
  France arriva a Denmark).
- Misura: `[completa]` = C0 (controllo, `Allies=si`), CL (+ catena_sbarchi), CF (+ catena_sbarchi + catena_forte), Asse =
  ASSE_CONSIGLIATO esplicito (7 interruttori, G90R), x semi 3699-3898 (600 partite). Prossimo seme libero 3899.
- Test: `CatenaSbarchiTest` (dati e interruttori spenti, registro, bonus, punteggio, inerzia, stato).
- Risultati (run 50082267590, semi 3699-3898, Asse consigliato G90R): vittorie Asse C0 160/200 (80%), CL 179/199 (90%,
  Fisher p=0,007), CF 184/199 (92%, p<0,001): la catena PEGGIORA gli Alleati, resta spenta e fuori dai consigliati
  (nessun push di produzione). Trasporti USA inattivi al R8 scendono (12,2 -> 4,1) ma restano piu' truppe in patria e meno
  sbarchi. Due partite (CL 3758, CF 3883) ferme al R3 per `IllegalStateException` "Attackers and defenders ... duplicates"
  in `ProSimulateTurnUtils.simulateBattles` (mai in C0: probabilmente legato alla catena). Dettagli:
  `/mnt/project-files/risultati/catena-17dic.md`.

### Step LINEA DEL TEMPO — "Torna indietro" in partita (2026-12-17, branch `linea-tempo`)

Richiesta di Matteo: tornare a un punto della partita (anche dopo che l'AI ha mosso) e ripartire da li'. Verifica
prima: "Save Game at this point (BETA)" della Storia salva lo stato dei delegate ATTUALE (battaglie in sospeso perse
se si sceglie l'inizio della fase Battaglia) e non riporta indietro la memoria Pro+ (proprieta' scritte senza Change):
scartato. Soluzione: salvataggi veri tra due step, nello stesso punto degli autosave del motore.
- Punti (`LineaDelTempo.punto`): giocatore umano = inizio turno (primo step suo del round, aste escluse) + Acquisto,
  Movimento di combattimento, Battaglie, Movimento non di combattimento, Piazzamento (dai nomi degli step:
  `GameStep.is*StepName`; airborne escluso); giocatore AI = solo inizio turno. Europe 1940 con 1 nazione umana: 6 + 5 =
  11 salvataggi a round.
- File: `<savedGames>/lineaDelTempo/<id partita>/R<round>_F<indice step>_<nazione>_<fase>.tsvg`; id = proprieta' stringa
  `Pro+ linea del tempo: id` (salvataggio apribile dalla TripleA ufficiale). Scrivere un punto cancella quelli dallo
  stesso punto in poi (dopo un ritorno il vecchio futuro sparisce alla prima fase giocata) e i round piu' vecchi degli
  ultimi 3; tenute le cartelle delle ultime 3 partite. Errori: solo log, la partita continua.
- Ripresa: il menu chiede conferma, `LineaDelTempo.richiediRipresa` + `ServerGame.stopGame`; a fine partita
  `GameSelectorModel.onGameEnded` carica quel file al posto del gioco predefinito e chiama `avviaRipresa`, che
  `MainPanelBuilder` collega al pulsante "Play" (solo se il pannello e' quello locale; tipi dei giocatori dal
  salvataggio).
- Test: `game-core` `LineaDelTempoTest` (nomi, fasi, pulizia, potatura, punti di un umano su revised); `smoke-testing`
  `LineaDelTempoGameTest` (WW2v3-1941 tutto AI: round 1 con un punto per nazione, ricarica dal terzo, la partita arriva
  al round 2 e riscrive gli stessi punti; ~70 s). Il giro UI (menu, chiusura, ricarica, Play automatico) NON e'
  testabile qui: da provare in partita. WW2v3 alterna Americans e Chinese nello stesso turno: per questo "inizio turno"
  = primo step del giocatore nel round, non "step precedente di un altro".
- Chiusura (17/12, richiesta di Matteo per non accumulare file): `LineaDelTempo.allaChiusura`, chiamata da
  `TripleAFrame.stopGame` (Leave Game, Exit Program, fine partita; NON con "Torna indietro", ripresa in attesa).
  Partita salvata dall'utente (File > Save -> `segnaSalvataggio`, oppure avviata da un suo salvataggio:
  `daSalvataggioUtente` = nome del file non della linea del tempo) => file segno `salvata.txt` nella cartella e alla
  chiusura restano solo i punti dell'ultimo round; mai salvata => cartella cancellata. Durante il gioco restano 3 round.
- Fix 19/12 (partita vera di Matteo: un punto riaperto dopo aver chiuso TripleA non ricordava chi era umano e chi AI):
  il motore scrive il tipo dei giocatori (`GamePlayer.whoAmI`) solo dal secondo step con un giocatore
  (`ServerGame.addPlayerTypesToGameData`, `firstRun`), quindi i primi punti di una partita nuova (R1, primi step della
  prima nazione) erano salvati con `null: no_one` e la schermata dei giocatori tornava ai tipi predefiniti della mappa.
  `ServerGame.tipiGiocatoriPerLineaDelTempo` (solo con la linea del tempo, solo partite locali) scrive gli stessi valori
  prima del salvataggio del punto. `LineaDelTempoGameTest` controlla che ogni punto ricordi i giocatori.
- CI: `proplus-release.yml` builda anche il branch `linea-tempo` e pubblica nella release `linea-tempo-latest` (zip
  senza `aggiorna.ps1`, cosi' l'aggiornamento automatico non lo sostituisce con proplus-latest); autoplay solo su
  `proplus`.
### Step CATENA 2 — rinforzo dei nodi, tenuta coi rinforzi alleati, progresso (2026-12-18)

Origine: run 17/12 (catena 1 peggiora gli Alleati) e analisi del 18/12: il rifiuto della rete contava come fallimento (circa
1.000 casi) e chiudeva il settore quasi sempre al R4, bug della base persa al R2-R3 (USA non alleati del Regno Unito prima della
guerra), emergenza quasi solo sull'Egitto gia' perso, nodi tenuti mediana 1, nessuno sbarco su territori gia' nostri. Specifica
concordata con Matteo (18/12):
- Rinforzo dei nodi (scopo principale): nel non combattimento, dopo la spola, i trasporti carichi che arrivano accanto a un nodo
  tenuto del settore (o a terra alleata del settore confinante col nemico) che non regge sbarcano li', un trasporto alla volta
  finche' l'Asse lo riprende al massimo con la soglia dei nodi; se non regge neanche con tutti, niente (`CATENA_RINFORZO_INUTILE`;
  la prima partita locale buttava 12 unita' su un nodo che restava al 100%).
- Tenuta al contrattacco: difensori presenti + superstiti/sbarcati + unita' gia' prenotate + rinforzi delle nazioni alleate che
  muovono dopo chi sbarca e prima del contrattaccante principale (nazione con piu' TUV nell'attacco massimo; ordine dei turni dai
  passi del gioco): truppe confinanti (non dalle capitali), aerei con difesa in portata (non bombardieri strategici), carico dei
  loro trasporti entro 2 zone. Attacco tedesco su un nodo USA: Regno Unito e Francia; italiano: solo Regno Unito.
- Prenotazioni: i rinforzi contati per uno sbarco o un rinforzo fatto sono prenotati (stato della catena); la nazione li muove li'
  per primi nel suo non combattimento (prima di Hard) e Hard non li usa negli attacchi. Esito per prenotazione nel registro.
- Settore: raggio 1; cambia solo per base passata al nemico (bug corretto: prima bastava "non alleata"), bersaglio preso o 2 round
  senza progresso (nodi tenuti in piu' o forza alleata di terra nel settore cresciuta di almeno 1 TUV), contati dal R4. Il rifiuto
  della rete e' `CATENA_AMMASSO`, non fallimento. Stallo della rete = almeno 1 round senza progresso. Emergenza tolta. Inerzia a
  bonus tolta (cambio solo per uscita forzata).
- Soglie: bersagli importanti 50% (rete), nodi 50% o 33% (`catena_nodi33`), entrambe coi rinforzi.
- Acquisti: solo trasporti (`truppe_max_turno` 0: nella run 17/12 la fanteria per la catena toglieva PU a Hard).
- Crash del R3 della run 17/12 (`IllegalStateException` duplicati nella simulazione d'acquisto di Hard, 2 partite su 400): non
  riprodotto in locale; aggiunti controlli nella spola (unita' ancora al porto, non gia' a bordo, trasporto nella zona).
- Misura: `[completa]` = K0 (controllo, `Allies=si`), N50 (+ catena_sbarchi), N33 (+ catena_sbarchi + catena_nodi33), Asse =
  ASSE_CONSIGLIATO esplicito, x semi 3899-4098 (600 partite). Prossimo seme libero 4099.
- Test: `CatenaSbarchiTest` (dati, interruttori, punteggio, progresso, round senza progresso, scelta, nazioni che rinforzano,
  stato).
- RISULTATO run 50275201969 (commit 689fed1, 597 partite valide): vittorie Asse K0 157/200, N50 180/200 (p 0.002), N33 177/197
  (p 0.002): peggiora, NON promossa. Mosca entro R8 30% -> 42-44%; truppe USA+UK+FRA in Europa/Africa + a bordo al R7 27,9 -> 25,8.
  Cause: (A) UK compra trasporti dal R1 e li perde (7,0 persi entro R7 contro 2,2); (B) USA restano a bordo (in mare al R8 11,9
  contro 2,3; sul continente 4,8 contro 12,2), rinforzo dei nodi saltato 81-89% (tutto o niente, ripresa 100% anche con tutti i
  trasporti in portata), e ~5 sbarchi USA per partita che vincono e tengono (14-16 unita') bloccati SOLO dai trasporti esposti
  (`RETE_ESPOSTA`, anche in K0: e' una regola della rete in produzione); (C) settore chiuso al R5 nel 96% delle partite. 3 crash al
  R3 (duplicati nel calcolo battaglie di Hard, solo con catena: N33 semi 3963, 4004, 4061). Estratto
  /mnt/project-files/risultati/catena2-18dic.md.

### Step CATENA 3 — correzioni dalla run della catena 2 (2026-12-18 sera)

Approvato da Matteo ("ok") dopo l'analisi in chat. Stessi interruttori (`catena_sbarchi`, `catena_nodi33`), spenti di default.
- UK: niente spola ne' ordini di trasporti della catena prima del R4 (`dal_round_per_nazione` {"British": 4}, `Config.primoRound`).
- Progresso: contato solo da quando la catena e' avviata nel settore (primo sbarco o nodo tenuto, `Stato.avviatoDal`, azzerato al
  cambio), al piu' tardi `round_max_attesa_avvio` (4) round dopo max(scelta, R4) (`inizioConteggio`, puro).
- Rinforzo dei nodi: anche parziale se la ripresa dell'Asse scende di almeno `riduzione_minima_rinforzo` (20) punti
  (`parziale` nella riga); riga `CATENA_RINFORZO_QUADRO` a ogni turno (trasporti carichi, nodi, che reggono, senza trasporti in
  portata, inutili, rinforzati).
- Raduno (`SbarcoConcentrato.raduno`): con la catena le zone accanto ai nodi del settore (`nodiDaRinforzare`) vengono prima di ogni
  bersaglio.
- Esposizione: con la catena uno sbarco che tiene (ripresa <= soglia del suo tipo) si fa anche coi trasporti esposti
  (`esposizione_ignorata` nei candidati della rete). Nelle prove locali gli USA sbarcano di piu' ma perdono piu' trasporti.
- Misura: `[completa]` = K0 / N50 / N33 come catena 2, semi 4099-4298 (600 partite). Prossimo seme libero 4299.
- RISULTATO run 50342443797 (commit 5a5d44f, 600 partite, 0 crash): vittorie Asse K0 156/200, N50 176/200 (p 0.011), N33 173/200
  (p 0.036): peggiora ancora, NON promossa. Meglio della catena 2: Mosca entro R8 38% -> 31-34% (non significativo), trasporti UK
  non piu' persi presto, settore non si chiude piu' al R5, truppe Europa/Africa + a bordo al R7 27,3 -> 31. Resta: ~14 unita' USA
  ferme in mare dal R8 (continente R7 4,4 contro 10,5), stessi sbarchi totali del controllo; nodi esaminati: 47% senza trasporti in
  portata, 45% dei turni USA senza nodi nel settore. Estratto /mnt/project-files/risultati/catena3-18dic.md.

### Step SBARCHI ESPOSTI — la regola dei trasporti esposti misurata da sola (2026-12-18 notte)

Scelta di Matteo dopo la catena 3: misurare da sola la regola della rete che scarta (`RETE_ESPOSTA`) uno sbarco che vince e tiene
solo perche' i trasporti restano esposti (nella run catena 2 ~5 sbarchi USA a partita, 14-16 unita', anche nel controllo).
- Interruttore nuovo `StrategaInterruttori.SBARCHI_ESPOSTI` (`sbarchi_esposti`), spento di default, in nessuna casella. Con la rete
  accesa, uno sbarco che tiene (ripresa <= soglia del suo tipo) non e' scartato per l'esposizione dei trasporti
  (`ReteSbarchi.sbarchiEsposti`, stessa regola della catena 3; `esposizione_ignorata` nei candidati). Vale per USA e Regno Unito.
- Misura: `[completa]` = K0 (`Allies=si`) contro E1 (`Allies=si` + `sbarchi_esposti`), Asse = ASSE_CONSIGLIATO esplicito, semi
  4299-4598 (600 partite). Prossimo seme libero 4599.
- RISULTATO run 50411548959 (600 partite, 0 crash): vittorie Asse K0 239/300, E1 240/300 (nessun effetto); Mosca entro R8 42% ->
  29% (p 0.002), round mediano di caduta R8 -> R10, vittoria Asse mediana R17 -> R19; USA sbarcano entro R6 72% -> 81%, primo
  sbarco USA R6 -> R5, unita' sbarcate entro R6 6,8 -> 8,2; trasporti persi entro R7 quasi uguali (+0,2-0,3). Estratto
  /mnt/project-files/risultati/sbarchi-esposti-19dic.md.
- 19/12 Matteo: in PRODUZIONE. `sbarchi_esposti` in `Stratega.ALLEATI_CONSIGLIATI` (13 interruttori), flag di profilo
  `sbarchi_esposti` (profili PF1 con la casella Alleati salvata accesa lo ricevono), testo della casella aggiornato. Da qui
  `Allies=si` comprende gli sbarchi esposti: per un controllo senza servono una lista esplicita.

### Step PRESIDIO ALLEATO - le truppe libere USA/UK su una base alleata di valore che cosi' tiene (2026-12-20)

Partita di Matteo 19-20/12 (Germania e Italia umane): dal R8 gli USA lasciano Gibilterra vuota e sbarcano in Africa Occidentale /
Equatoriale Francese per poi camminare verso l'Egitto. Causa: SbarcoConcentrato e la rete sbarcano solo su bersagli nemici, la
catena (unica che rinforzava basi alleate) e' spenta, Hard difende solo cio' che `canHold` (Gibilterra 0%) e ignora l'obiettivo
italiano; il suo scarico anfibio sceglie un territorio sicuro vicino al bersaglio di valore (Africa Occidentale).
- Leva nuova `PresidioAlleato` (`presidio-alleato.json`), interruttori `presidio_alleato` (muove) e `presidio_ombra` (calcola e
  scrive soltanto), spenti, in nessuna casella. Solo USA e Regno Unito, mossa non di combattimento DOPO SbarcoConcentrato (gli
  sbarchi d'attacco vengono prima), PRIMA di Hard: carichi liberi = trasporti carichi che nessuna leva tiene + trasporti vuoti gia'
  accanto a un porto con truppe libere (`CatenaSbarchi.porti` + `guardia` di capitali e fabbriche). Basi = territori propri o alleati
  costieri (non la propria capitale) con valore = `ProNationalObjectiveUtils.stake` + produzione + 5 se citta'/capitale; mai senza
  obiettivi, citta' o fabbrica. Solo basi minacciate (opzioni d'attacco dell'Asse, una sola `ProTerritoryManager` per turno), le 4
  di valore piu' alto. Tenuta: ripresa dell'Asse (stima di Hard) contro difensori + carichi + rinforzi DI TERRA delle nazioni alleate
  che muovono prima del contrattacco (aerei esclusi: non si prenotano); scartata se tiene gia' o se non tiene nemmeno con tutto;
  altrimenti il minimo di trasporti per bisezione (`minimo`). Trasporti: scorta minima (`SbarcoConcentrato.scorta`, ora
  package-private); senza scorta sufficiente si scarica solo se la perdita attesa (vittoria nemica x TUV per zona) < valore base
  (`scaricoAmmesso`). Max 2 basi a turno. Il presidio resta (tenuto fuori dalla mossa di Hard) finche' la base e' minacciata.
  Rinforzi prenotati con `CatenaSbarchi.prenota`; le prenotazioni ora funzionano con `CatenaSbarchi.prenotazioniAttive` = catena
  O presidio (spenti entrambi: come prima). Registro: tipo `presidio_alleato`, motivi `PRESIDIO_TURNO`, `PRESIDIO_OMBRA`,
  `PRESIDIO_ESEGUITO`. Stato per nazione in `Pro+ presidio alleato: <nazione>` (contatori + presidi).
- Misura nel riepilogo di ogni round (`Monitor`, chiave `presidio`, anche a leva spenta): proprietari di Gibilterra ed Egitto,
  contatori della leva, `unita_lontane` (unita' di terra a piu' di 3 passi di terra dal territorio nemico piu' vicino, fuori dai
  territori di partenza e dalle citta').
- Prova locale seme 4599, 9 round: il Regno Unito presidia Egitto (R5, R9) e Gibilterra (R6); gli USA scartano Gibilterra al R9
  per i trasporti esposti (perdita attesa 7 TUV > valore 5). Corretto dopo la prova: le basi non minacciate (patria USA) non
  occupano piu' i 4 posti.
- Misura preliminare: `[completa]` = PO (`Allies=si` + `presidio_ombra`) e PA (`Allies=si` + `presidio_alleato`), semi 4599-4618
  (40 partite), run 50559925495, nessuna eccezione.
- Esito preliminare (20 partite per configurazione):
  - Vittorie Alleati 5/20 sia in PO sia in PA; il campione e' troppo piccolo per dire qualcosa.
  - PO (ombra): 770 turni USA/UK. In 545 c'e' un carico libero, in 267 una base alleata minacciata, in 68 (9%) una base
    tenibile. Scarti: non tenibile nemmeno con tutto 180, tiene gia' 142, trasporti esposti 58.
  - PA: 58 presidi eseguiti (USA 31, UK 27; 133 unita'). Basi: Gibilterra 25, Egitto 13, Marocco 11, Normandia 4.
  - Gibilterra alleata al R6/R8/R10 in 19/20 partite in entrambe le configurazioni: la perdita vista da Matteo e' rara.
  - Unita' USA lontane dal fronte, media: R6 1,9 (PO) / 2,5 (PA); R10 8,3 (PO) / 5,3 (PA).
- Misura piena: `[completa]` = K0 (`Allies=si`) e PA (`Allies=si` + `presidio_alleato`), semi 4619-4918 (600 partite,
  tre blocchi). Prossimo seme libero 4919.
- Esito misura piena (run 50565821776, commit 0c0a498, 300+300 partite, tutte completate, nessun errore):
  - Vittorie Alleati: K0 78/300 (26,0%), PA 72/300 (24,0%); differenza -2 punti, z=0,57, non significativa.
  - Egitto alleato al R6: K0 212/300 (70,7%), PA 236/300 (78,7%), z=2,25 (p circa 0,02); al R8 81% contro 84%; al R10
    88% contro 91%. Gibilterra alleata al R6: 95% contro 97% (gia' quasi sempre tenuta).
  - Reddito italiano medio R6 17,0 contro 16,1; R10 16,0 contro 15,1. Unita' USA lontane R10 4,9 contro 4,1.
  - PA: 887 presidi eseguiti, 2580 unita' sbarcate su basi alleate.
  - Lettura: la leva tiene meglio l'Egitto e toglie un po' di reddito all'Italia, ma non sposta le vittorie (anzi -2 punti,
    entro il rumore). Non aggiunta ad ALLEATI_CONSIGLIATI: la regola era aggiungerla solo se le vittorie non peggiorano.
    Resta disponibile come interruttore (decisione finale di Matteo).
- 20/12 sera, decisione di Matteo: `presidio_alleato` entra in "Alleati consigliati" (quindi anche in "Alleati forti"),
  nonostante le vittorie invariate (72 contro 78 su 300, non significativo), per l'Egitto tenuto di piu'. Stesso schema di
  `sbarchi_esposti`: `Stratega.ALLEATI_CONSIGLIATI` + `profile.presidioAlleato()`, chiave `presidio_alleato` in
  `ProfiloStratega` (un profilo PF1 con la casella Alleati accesa la riceve accesa), pannello e `LEGGIMI.txt`. Il default
  dell'interruttore resta spento fuori dalla casella; `presidio_ombra` in nessuna casella. Con `Allies=si` in autoplay il
  controllo ora include il presidio.

### Step PRESSIONE A OVEST - rete pesata, minaccia a ovest e combo (2026-12-20 sera)

Origine: analisi delle 600 partite K0/PA (Mosca decide: Alleati 129/129 quando non cade, 0/133 se cade entro R7; nelle
partite senza caduta la Germania ha al R4 10,6 unita' a ovest e 40 a est contro 4,3 e 59) e domanda di Matteo sul peso
dei bersagli ("punteggio proporzionale alla distanza dai territori chiave"). Matteo: "fai sia questa, che la minaccia
ad ovest che la combo".
- Dati in `proplus/strategia/pressione-ovest.json`, classe `PressioneOvest`, interruttori `rete_pesata` e
  `minaccia_ovest` (Alleati, spenti, in nessuna casella). Registro: tipo `minaccia_ovest`, MINACCIA_TRASPORTI_AMMESSI /
  FERMATI, MINACCIA_SPOLA (piu' CATENA_SPOLA della spola riusata).
- `rete_pesata` (con `rete_sbarchi`): `ReteSbarchi.valoreRete` pesa ogni bersaglio importante con `pesi` (Francia,
  Germania, Germania Ovest, Sud Italia 3; Nord Italia 2; altri 1) e la distanza con 0,5^(d-1) fino a 4 passi (prima:
  1 / 0,5 / zero oltre 2). Il raduno (`valoreRaduno`) e la scelta delle prese usano anche il peso del bersaglio stesso
  (`pesoProprio`). Dopo l'attesa massima lo sbarco forzato va solo su bersagli importanti o con valore di rete pesato,
  scelto per scambio + valore di rete pesato (`SbarcoConcentrato.dopoAttesaPesata`).
- `minaccia_ovest` (con `sbarco_concentrato`): dal primo round della nazione (UK 2, USA 3) la spola della catena
  (`CatenaSbarchi.spola`, senza settore; la condizione sul primo round della catena vale solo con la catena accesa)
  carica i trasporti vuoti con le truppe ferme ai porti (guardia di capitali e fabbriche), e il raduno di
  `sbarco_concentrato` li porta verso le zone di valore piu' alto (nessuna base fissa). Acquisto: nuovo hook di Hard
  `ProTuning.buysNewTransports` (default true, Hard identica; in `ProPurchaseAi` prima dell'acquisto di un trasporto
  nuovo nel passo mare); Pro+ risponde false per gli USA con almeno 4 trasporti vuoti accanto alle proprie fabbriche.
  Il carico dei trasporti esistenti si compra come prima.
- Test: `PressioneOvestTest` (3); verdi anche ReteSbarchi, Catena, Presidio, Pannello, golden Hard/Pro+/Nudo
  (`HardNeutralityGoldenTest` fallisce come prima, gia' noto).
- Prova locale (seme 4919, 7 round, combo): 0 eccezioni; USA: trasporti vuoti 0/9-0/12 dal R3 al R6 (5 caricati al R3),
  stop ai trasporti nuovi al R2 (4 vuoti); 14 unita' USA in Normandia al R7; il Regno Unito carica anche fuori Europa
  (Persia, Somalia: la spola carica in ogni porto).
- Misura preliminare: `[completa]` = K0, RP, MO, RM x semi 4919-4928 (40 partite), run 50680698097, 0 errori.
- Esito preliminare (10 partite per configurazione, rumore alto): vittorie Alleati K0 3, RP 3, MO 0, RM 1; Mosca mai
  caduta 2 / 3 / 0 / 1; tedeschi a ovest al R4 7,7 / 6,3 / 2,9 / 5,6 (a est 52 / 54 / 65 / 51): la minaccia NON
  trattiene i tedeschi a ovest nel preliminare. Trasporti USA vuoti al R8 13,1 / 9,8 / 3,2 / 5,2 (la spola funziona);
  USA in Europa occidentale al R8 2,8 / 4,9 / 4,5 / 1,8. Misura piena lanciata comunque (Matteo voleva il quadro completo).
- Misura piena: `[completa]` = K0, RP, MO, RM x semi 4929-5078 (600 partite, tre blocchi). Prossimo seme libero 5079.

### Step ORCHESTRATORE OVEST - fasi del fronte ovest USA (2026-12-21)

Origine: preliminare della pressione a ovest (minaccia_ovest peggiora: gli inglesi caricano e portano i trasporti in mare
aperto, la Germania li affonda e spende meno in difesa; gli USA restano nelle acque americane fino al loro R3 per regola
della mappa, quindi la minaccia USA si vede a Berlino solo dal R5). Matteo: "ci vuole un orchestratore che faccia
scattare le leve opportune a seconda del contesto"; poi: base Londra o Gibilterra decisa dal valore, porto +1 contato.
- Classe `FronteOvest`, dati `proplus/strategia/fronte-ovest.json`, interruttore `orchestratore_ovest` (Alleati, spento,
  in nessuna casella; con `sbarco_concentrato`). Solo USA; Regno Unito come Hard; presidio_alleato invariato.
- Fasi (riga `fronte_ovest` FASE_PREPARAZIONE / FASE_PRESSIONE / FASE_SBARCO dopo il combattimento di sbarco
  concentrato): SBARCO se c'e' stato uno sbarco nel round; PREPARAZIONE se nessun trasporto carico e nessuna pressione
  in corso (l'orologio della verifica non parte); altrimenti PRESSIONE.
- In PRESSIONE: niente sbarchi dopo l'attesa (`st.ovest.trattenuti`), salvo pressione inefficace = dopo
  `round_verifica` 2 round i tedeschi in `territori_ovest` non sono cresciuti di `crescita_minima` 3. La spola di
  `minaccia_ovest` e lo stop ai trasporti nuovi valgono per gli USA (`PressioneOvest.minaccia` vero anche con
  l'orchestratore). Il raduno va nella zona di mare accanto a una base (`basi`: United Kingdom, Gibraltar) che minaccia
  piu' valore (somma valore Hard x peso di pressione-ovest dei bersagli importanti raggiungibili il turno dopo, porto
  incluso), sicura come il raduno (`scegliRaduno`), con inerzia (`st.ovest.base` per prima).
- Porto +1 (`SbarcoConcentrato.bonusPorto`, porti alleati non danneggiati, come `MoveDelegate.giveBonusMovementToUnits`):
  contato nel raduno e nelle basi SOLO con l'orchestratore acceso (il controllo resta identico).
- Test `FronteOvestTest` (4). Prove locali (semi 4920, 4922, 10 round): 0 eccezioni; PREPARAZIONE R1-R3, PRESSIONE al R4
  base Londra (zone 109/110), sbarco in Normandia al R5, base Gibilterra scelta una volta (R10, seme 4920); nessuno
  sbarco in Africa; Francia ripresa al R7 in entrambe.

### Step PORTATA - porto e aeroporto +1 in tutte le stime delle leve (2026-12-21)
- Matteo: "il +1 dei porti va contato in tutti i ragionamenti, poi rilanciare i test". Le mosse vere
  avevano gia' il bonus (lo da' il motore) e anche Hard lo conta nella previsione delle mosse nemiche
  (`ProTerritoryManager.getUnitRange`); mancava nelle stime "dove arrivo / cosa raggiungo" scritte per Pro+.
- `proplus/Portata.java`: `bonus(data, unit, t)` e `movimento(...)` come `MoveDelegate.giveBonusMovementToUnits`
  (datori alleati non disabilitati nello stesso territorio; per una nave anche la terra vicina = porto; per
  un'unita' di terra il mare vicino). Usata in: ReteSbarchi.convergenza, SbarcoConcentrato.raduno (sempre,
  non piu' solo con l'orchestratore) e bonusPorto, SbarcoCoordinato, StrategaCandidati (4 punti),
  TestaDiPonte, strategia/Ingresso, OperazioniAnfibie, OperazioniCongiunte (10 punti), CatenaSbarchi
  (aerei), DifesaAerea, Compiti, BombardamentoGermania, BombardamentoMosca, Assedio.
- Non toccati (gia' giusti o non stime di portata): AereiCorretti e SquadraGibilterra (avevano gia' il bonus),
  CittaPonte/CatenaSbarchi acquisti (tempo di ciclo di massima), SnodoAlleati/StrumentiRitardo (classificano
  le unita' "veloci"), OperazioniCongiunte riga dell'acquisto (tipo di unita', nessun luogo).
- Test: 793 test AI, 1 rosso gia' noto (HardNeutralityGoldenTest). Due partite locali seme 4920 complete, 0 errori.
- Misura: `[completa]` = K0 vs OR (orchestratore_ovest), entrambi con la correzione, semi 5079-5228
  (300 partite, due blocchi). Prossimo seme libero 5229. NB: il controllo K0 qui NON e' confrontabile
  con le misure precedenti (cambia la portata in tutte le leve).

### Esito misura piena PRESSIONE A OVEST (run 50758122337, 600 partite, semi 4929-5078, 0 errori)
| conf | vittorie Alleati | Mosca cade (entro R7) | Roma cade | tedeschi ovest R4/R6 | est R4 | difesa GER R4 (PU) | trasporti USA inattivi R8 | trasporti UK persi R3 |
|---|---|---|---|---|---|---|---|---|
| K0 | 35/150 (23%) | 121 (38) | 42 | 6.4 / 16.6 | 50.2 | 8.5 | 12.9 | 0.4 |
| RP | 29/150 (19%) | 125 (41) | 40 | 5.9 / 15.5 | 50.6 | 6.3 | 11.9 | 0.6 |
| MO | 21/150 (14%) | 131 (41) | 39 | 4.3 / 13.0 | 49.2 | 7.1 | 4.2 | 0.8 |
| RM | 30/150 (20%) | 122 (29) | 50 | 4.6 / 12.9 | 49.7 | 6.6 | 4.4 | 0.8 |
- MO peggio di K0 (z = 2.1, p ~ 0.04); RP e RM non diversi da K0 (z < 1). Nessuna delle tre entra nelle caselle.
- Conferma il preliminare: la minaccia riempie i trasporti USA (inattivi 12.9 -> 4.2) ma la Germania NON sposta
  truppe a ovest (anzi meno: 6.4 -> 4.3 al R4) e non spende di piu' in difesa; UK perde piu' trasporti.
  Da qui l'orchestratore (USA soli, pressione solo con forza caricata, sbarco dopo).

### Step SPOLA - i trasporti vuoti tornano dove ci sono truppe (2026-12-21)
- Matteo: "scriviamola come regola, una di base che vale per tutti (USA ed UK, anche Italia)" e "tiene conto del
  rischio di contrattacco?". Analisi (600 partite K0): dal R8 13-16 trasporti USA su 17-18 vuoti e fermi mentre
  14-16 truppe aspettano ai porti. Causa: Hard ragiona un turno alla volta; per i vuoti ("Move empty transports
  to best loading territory", ProNonCombatMoveAi) ordina per valore crescente = valore territorio + 0.5 x turni
  - 0.1 x truppe (le truppe pesano pochissimo) e muove solo su tappe "canHold"; la spola della catena
  (CatenaSbarchi.spola) era accesa solo con catena/minaccia e prendeva come porto qualunque costa con truppe.
- `proplus/Spola.java` + `spola.json`, interruttore `spola` (spento, in nessuna casella), nazioni USA, UK, Italia:
  porti = costa alleata con truppe libere (guardia di capitali/fabbriche come la catena) + fabbriche proprie sulla
  costa (contano anche 2 x produzione); prenotazione greedy per distanza: un porto vale se il carico libero (al
  netto dei trasporti gia' prenotati) e' >= carico_minimo 4; tappa = la piu' lontana del percorso con vittoria
  nemica stimata <= soglia_rischio 40 (ProTerritoryManager + calcolatore, contro trasporto + navi alleate che
  coprono), altrimenti resta se e' sicuro; al porto carica se c'e' sbarco concentrato (il pieno va al raduno),
  altrimenti (Italia) aspetta e carica Hard. Con orchestratore_ovest gli USA usano solo la patria.
- Aggancio: SbarcoConcentrato.nonCombattimento (sostituisce CatenaSbarchi.spola quando spola e' accesa) e
  ProPlusAi per chi non ha sbarco concentrato. Tipo registro `spola_trasporti`, motivo SPOLA_TURNO.
- Test SpolaTest 3/3. Partita locale seme 4930 (spola accesa per entrambe): 0 errori, i vuoti USA passano da
  4-5 a 0-1 nei primi round; al R5 gli USA perdono 8 trasporti carichi in viaggio verso la zona 109 con un solo
  incrociatore di scorta (il raduno di sbarco_concentrato in viaggio non controlla le tappe: problema gia' noto,
  non della spola, ma la spola ne aumenta il carico). Da misurare.

### Esito misura ORCHESTRATORE OVEST (run 50815760087, 300 partite, semi 5079-5228, 0 errori; portata corretta in entrambe)
| conf | vittorie Alleati | Roma cade (round medio) | Berlino cade | Mosca cade (entro R7) | Parigi liberata | trasporti USA vuoti R8 | tedeschi ovest R8 |
|---|---|---|---|---|---|---|---|
| K0 | 33/150 (22%) | 46 (R16.1) | 33 | 123 (44) | 55% | 12.8 | 24.6 |
| OR | 30/150 (20%) | 81 (R12.2) | 30 | 123 (37) | 67% | 4.6 | 21.4 |
- Vittorie non diverse (z ~0.5). Roma cade molto piu' spesso e prima (z ~4): la base Gibilterra (zone 91/92 in ~1/3
  dei raduni di pressione) apre il Mediterraneo (95 sbarchi in Italia del Sud). Berlino non cade di piu': la vittoria
  alleata richiede entrambe. Basi: 109/110 (Londra) 535 raduni, 91/92 (Gibilterra) 332. Non entra nelle caselle da sola.
- Misura successiva `[completa]`: K0 / SP (+spola Asse e Alleati) / OS (+spola+orchestratore), semi 5229-5378
  (450 partite, tre blocchi). Prossimo seme libero 5379.
- Dettaglio USA K0 vs OR (stessa run, medie per partita): unita' USA in mare dal R8 10-12 (OR) contro ~1 (K0): la
  spola (vecchia, solo OR) carica bene (6.2 unita'/turno, 95% da Central/Eastern US, 1.9 truppe lasciate ai porti),
  ma i carichi aspettano al raduno (soglia 70%). Sbarcate R4-12: K0 46.6, OR 42.9 (OR piu' Normandia e Italia del
  Sud, quasi niente Marocco/Italia del Nord). Trasporti persi R5: OR 3.0, K0 0.9 (convogli carichi poco scortati).
  Fix candidati: tappe sicure per i convogli carichi verso il raduno; uscita dal raduno dopo 1-2 turni di attesa.
- Correzione 21/12 sera (Matteo: "fai la correzzione e rilancia la run"): con `spola` accesa anche i convogli carichi
  diretti al raduno (SbarcoConcentrato, blocco "the gathering") si fermano solo su tappe con vittoria nemica <=
  soglia_rischio (Spola.rischi/tappa; la zona di raduno resta coperta dalla scorta); riga RADUNO ha
  `fermati_per_rischio`. Prova seme 4930 (spola+orchestratore, 7 round): 0 errori, nessuna perdita in viaggio; al R5
  persi 7 trasporti nella zona di scarico 96 dopo lo sbarco su Tobruk (scorta non basta, minaccia 3 bombardieri +
  2 tattici): problema diverso, della decisione di sbarco, non del viaggio.
- La run spola (50884370351) e' stata annullata dal nuovo invio. Nuova misura notturna `[completa]`: K0/SP/OS, semi
  5229-5528 = 900 partite in tre blocchi. Prossimo seme libero 5529.

#### Risultati misura notturna spola (run 50894523037, 22/12/2026, 900 partite, 0 errori)
300 partite per configurazione, semi 5229-5528. K0 = consigliati; SP = + spola (Asse/Italia e Alleati);
OS = SP + orchestratore_ovest. Valori medi; z tra K0 e SP/OS.
| | K0 | SP | OS |
|---|---|---|---|
| Vittoria Alleati | 21% | 21% | 24% (z~0.9, non significativo) |
| Roma cade | 31% (R16.0) | 60% (R11.7) | 65% (R11.0) (z~7) |
| Berlino cade | 22% | 21% | 24% |
| Mosca cade | 81% (R10.7) | 81% | 78% |
| Parigi liberata | 53% (R10.8) | 64% (R9.4) | 62% (R9.9) (z~2.7) |
| Trasporti USA inattivi R8 | 12.0 | 7.0 | 7.5 |
| Unita' USA in mare R8 | 1.6 | 9.1 | 8.0 |
| Unita' USA sbarcate R1-12 | 44.6 | 45.0 | 42.1 |
| Unita' UK sbarcate R1-12 | 23.5 | 28.3 | 28.9 |
| Trasporti USA persi (cum. R12) | 0.68 | 0.82 | 0.69 |
| Tedeschi a ovest R8 | 24.6 | 22.6 | 21.9 |
Lettura: la spola funziona come meccanica (inattivi -40%, perdite invariate, tappe rischiose rare: USA 0.13/turno,
UK 0.49) e sposta molto il Mediterraneo (Roma), ma non cambia l'esito: l'Asse vince ancora ~78% via Mosca.
L'orchestratore non aggiunge nulla oltre la spola. Nuovo collo di bottiglia: da R8 gli USA tengono 8-9 unita'
a bordo senza sbarcarle (sbarchi totali uguali a K0). Italia: spola senza effetto (0 carichi, nessuna truppa ai porti).
Prossimi candidati: perche' i convogli carichi non sbarcano (raduno/soglia 70%) e l'esposizione nella zona di scarico
(caso Tobruk, 7 trasporti persi in zona 96 nella partita di prova). Prossimo seme libero 5529.

#### Step RINFORZO A TERRA (22/12, Matteo: "sbarcare o su un terreno nuovo oppure rinforzando uno gia' tenuto e poi da terra raggiungere gli obiettivi")
- Analisi (SP, 300 partite, R6-12): 1506 RADUNO USA (9.6 unita' a bordo in media), 84% in zona 104 (davanti a
  Spagna/Portogallo) e 91 (Marocco). Cause: si sbarca solo su terra nemica con vittoria >= 70%; mai su terra amica;
  lo sbarco dopo l'attesa e' raro (46 volte) perche' la rete lo filtra (RETE_RINVIO 267, RETE_ESPOSTA 201 nei turni
  di raduno). Nel 45% delle unita'-turno in attesa una costa occidentale alleata era a un passo.
- Nuova classe `RinforzoATerra` (interruttore `rinforzo_a_terra`, spento, in nessuna casella; dati
  `proplus/strategia/rinforzo-a-terra.json`): nel non combattimento di `SbarcoConcentrato`, prima del raduno, i
  trasporti carichi rimasti a bordo scaricano su una testa di ponte alleata costiera entro `distanza_massima` 2
  territori di terra da bersagli validi (Matteo: "non e' necessario che confini ma che sia abbastanza vicino");
  valore = somma di `SbarcoConcentrato.valore` / distanza; ammessa se dopo lo scarico `CatenaSbarchi.tenuta` da'
  ripresa Asse <= 50 e la zona di scarico ha rischio `Spola.rischi` <= 40 (lezione di Tobruk). Non nella fase di
  pressione dell'orchestratore. `CatenaSbarchi.zonaVerso` ora package. Registro: tipo `rinforzo_a_terra`, motivi
  `RINFORZO_A_TERRA`, `RINFORZO_A_TERRA_NESSUNO`. Test `RinforzoATerraTest` (3).
- Partite di prova locali (semi 5229 10 round, 5230 12 round): 0 errori; nel 5230 uno scarico (5 unita' in French
  Equatorial Africa verso Egitto in mano all'Asse), due teste di ponte in Francia scartate per zona non sicura.
- Misura `[completa]`: SR = SP + rinforzo_a_terra sugli stessi semi 5229-5528 (300 partite), confronto con SP della
  run 50894523037. Prossimo seme libero 5529.
- Esito misura SR (run 51059804584, 300 partite semi 5229-5528, 0 errori) contro SP della run 50894523037, stessi
  semi: vittorie Alleati 21% / 21%; Roma cade 60% / 58%; Berlino 21% / 21%; Mosca 81% / 82%; Parigi liberata 64% /
  58%; unita' USA in mare R8 9.1 / 7.4; unita' USA sbarcate R1-12 45.0 / 46.7. La leva scarica 11.3 unita' a
  partita ma per due terzi in Marocco e Africa (Morocco, French West/Equatorial Africa, Belgian Congo); in Francia,
  Olanda, Germania occidentale 3-4 unita' a partita. Esiti: 387 scarichi, 765 zone non sicure, 31 non regge; nel 72%
  dei turni nessuna testa di ponte a portata. Non entra nelle caselle. Correzione possibile (non approvata): solo
  teste di ponte verso Parigi/Germania/Italia e scorta alla zona di scarico invece di rinunciare.

#### Spola nella base (22/12, Matteo: "Punto 1 ok mettilo in prod tra le leve di base")
- `spola` entra in `Stratega.ALLEATI_CONSIGLIATI` (quindi anche ALLEATI_FORTI); non nell'Asse (per l'Italia 0 carichi).
  Profilo: `ProfiloStratega.KEY_SPOLA`, `setAlleatiConsigliati` la accende, migrazione dei profili PF1 salvati con la
  casella Alleati accesa (come presidio_alleato); `Stratega` la legge dal profilo. Test aggiornati: `SpolaTest`,
  `PannelloConsigliatiTest` (EIGHT + "spola"). Suite Pro+ 506 test, solo HardNeutralityGoldenTest (noto).
- Da ora le misure con caselle "Allies=si" includono la spola: il K0 futuro = vecchio SP.
- Orchestratore ovest: con la spola di base gli resta solo trattenere i convogli (base + niente sbarco dopo
  l'attesa); resta spento. Analisi forze (6120 sbarchi USA in Europa, 900 partite): tenuta al turno dopo 21% (1-5
  truppe), 38% (6-10), 54% (11-15), 59% (21-30), 73% (>30); Normandia 79% con >=16, Olanda/Germania occ./Italia
  nord <= 41% anche con >=16. Minaccia sulla zona di scarico >100 TUV in ~40% dei casi (scorta media 84, 2.3
  trasporti persi). Acquisti USA R1-12: terra 28%, trasporti 28%, aerei 25%, navi 18% (~4-5 truppe/turno).

#### Step SCRAMBLE + FRONTE COMUNE (22/12 sera, Matteo: "vai con opzione 1 e 2 e poi parti con le simulazioni")
- `scramble_difesa` (spento, nessuna casella): `ForzaSbarco.vittoria` (tutti i controlli di sicurezza di zone di mare
  di Pro+: spola, sbarchi, raduno, teste di ponte) aggiunge ai difensori gli aerei alleati che possono fare scramble
  (`AlleatiR5.scramble`, regola della mappa): prima i caccia di Londra/Scozia non contavano e Londra sembrava
  insicura. Test `ScrambleDifesaTest` (110 Sea Zone: 2 caccia britannici + 1 francese).
- `fronte_comune` (spento, nessuna casella), `FronteComune` + `fronte-comune.json`:
  - acquisti USA (sostituiscono gli altri ordini): trasporti all'obiettivo del round (3,5,5,8,10; max 3/turno,
    ricomprati se affondati), 1 nave di scorta/turno finche' la scorta USA < 80 TUV (portaerei, poi corazzata,
    poi cacciatorpediniere), 1 aereo/turno fino a 3 bombardieri + 2 caccia + 2 tattici, il resto in coppie di
    terra: fante+artiglieria finche' la scorta comune (USA + navi UK entro 3 zone da 110) < 120 TUV, poi fante+carro
    (Matteo). Riserva del piano 90% (minimumShare): senza, la difesa di Hard spendeva 15 dei 35 PU del R1.
  - acquisti UK (prima degli altri ordini, riserva = quota_ovest 50%): 1 nave di scorta se la scorta comune e'
    sotto 120 (piazzamento Londra se non esposta, altrimenti Quebec), il resto della meta' in coppie a Londra.
  - non combattimento UK: le navi inglesi coprono i convogli USA carichi dove il nemico vince > 40% (scramble
    compreso), solo se cosi' reggono; non lasciano soli i trasporti inglesi.
  - base e direzione: nessuna regola fissa, restano allo sbarco concentrato (valore e sicurezza).
- Misura notturna 22-23/12: K0 (consigliati con spola), SC (+scramble_difesa), FC (+scramble_difesa+fronte_comune),
  semi 5529-5828 = 900 partite. Prossimo seme libero 5829.
- ESITO misura 51157377078 (900 partite, 0 errori): vittorie alleate K0 20%, SC 21%, FC 11% (60/62/32 su 300,
  ~3 sigma). FC: Mosca cade 91% (R9.8) vs 84% (R10.6), tedeschi a est R8 50 vs 45, reddito tedesco R10 58.7 vs
  55.5; USA truppe in patria R8 16.9 vs 12.3, sbarcate R1-12 40 vs 44 (collo di bottiglia della spola diretta,
  ~5 truppe/turno), aerei R8-12 45 PU vs 77 (bombardieri persi non rimpiazzati: meno danni alla Germania).
  UK piu' truppe a Londra (4.6 vs 2.7) e in Europa occ. R8 (4.5 vs 3.0). SC = K0. Entrambe restano spente.
- 23/12, Matteo: `scramble_difesa` nelle leve di base (ALLEATI_CONSIGLIATI, casella Alleati, migrazione profilo PF1):
  "corregge un errore di calcolo". Registro di FC: le righe di acquisto scritte sulla copia del gioco aprivano un
  diario nuovo a ogni chiamata (il riepilogo leggeva solo l'ultimo): ora attendono e vengono scritte all'inizio del
  non combattimento della stessa nazione. Monitor: `trasporti_fermi` (zona di ogni trasporto USA/UK fermo e vuoto,
  truppe proprie sulle coste vicine) per la diagnosi della spola.

#### Step SPOLA CORRETTA (23/12, Matteo: "vai lancia fino al punto 3")
- Difetto della spola (dal 21/12): una fabbrica propria valeva come porto con `produzione * 2` di carico anche senza
  truppe; a parita' di distanza vinceva l'ordine alfabetico (Central prima di Eastern United States, entrambi sulla 101
  Sea Zone) e il trasporto caricava solo dal porto prenotato. Correzione in `Spola`: `prenota` in due passate (prima le
  truppe presenti, poi la produzione per i trasporti rimasti) e carico da ogni porto sulla stessa zona. Registro
  `SPOLA_TURNO`: `vuoti_al_porto` per zona. Test nuovo in `SpolaTest` con i due porti sulla 101.
- Monitor: `trasporti_inattivi` conta TUTTI i trasporti vuoti (il motore azzera i movimenti a fine non combattimento);
  nuovo `trasporti_fermi_tutto_il_turno` = vuoti che non hanno cambiato zona. `sbarchi` conta solo terra nemica; nuovi
  `sbarchi_rinforzo` e `rinforzi_via_mare` = unita' portate via mare su terra propria o alleata (o presa nel turno).
  `trasporti_persi` e' per round, non cumulato.
- Due leve separate, spente e in nessuna casella (`TrasportiUsa`, `trasporti-usa.json`): `tetto_trasporti_usa` (la fase
  flotta di Hard non supera 10 trasporti; gli ordini dei piani dei primi round restano) e `precedenza_usa_ponte` (il ponte
  inglese lascia i trasporti USA vuoti che le truppe USA sulla stessa zona riempiono). `ProTuning.maxNewTransports`:
  nessun limite per Hard.
- Misura `[completa]`: K1 / TT / PU, semi 5529-5828 = 900 partite, un blocco per configurazione. K1 si confronta con SC
  della run 51157377078 (stesse leve, spola vecchia). `fronte_comune` resta fermo. Prossimo seme libero 5829.
- Controllo (run 51298634259, 40 partite: K1 x 20, TT e PU x 10, 0 errori): trasporti USA vuoti in zona 101 con truppe USA
  libere sulla costa R4-12 = 0 (SC, stessi 20 semi: 107). Le due leve agiscono (TT: circa 10 trasporti dal R6; PU: 4,3
  trasporti USA per il ponte invece di 12,7). Campione troppo piccolo per le vittorie: decide la misura piena.
- 23/12, Matteo: poche partite finche' si controlla la logica; le misure grandi solo quando la logica e' sicura. La run da 900
  e' stata fermata e sostituita da K1 / TT / PU x semi 5529-5558 = 90 partite: si leggono i comportamenti (trasporti,
  sbarchi, truppe in Europa), non le vittorie.
- ESITO (run 51310747295, 90 partite, semi 5529-5558, 0 errori; SC = stesse 30 partite con la spola vecchia):
  | | SC | K1 | TT | PU |
  |---|---|---|---|---|
  | trasporti USA vuoti con truppe sulla costa, R4-12 (totale) | 169 | 1 | 0 | 0 |
  | trasporti caricati per turno di spola | 3,50 | 3,54 | 2,42 | 3,19 |
  | trasporti vuoti senza truppe per turno di spola | 1,79 | 1,72 | 0,87 | 1,26 |
  | unita' USA sbarcate su terra nemica R1-12 | 43,9 | 49,5 | 27,9 | 53,0 |
  | USA in Europa occidentale R8 / R10 | 3,1 / 8,6 | 6,1 / 9,5 | 2,8 / 2,0 | 3,5 / 3,8 |
  | spesa USA terra / trasporti / aerei | 28/30/25% | 30/29/25% | 17/17/46% | 29/27/26% |
  | vittorie alleate su 30 (non significative) | 5 | 6 | 4 | 7 |
  - Spola corretta: tenuta. L'errore di porto e' sparito, ma i trasporti caricati per turno NON aumentano: il limite sono
    le truppe pronte sulla costa. Solo USA in Europa R8 supera il rumore (+3,0 +-2,7); a R10 la differenza sparisce.
  - `tetto_trasporti_usa`: prova NON valida per l'idea "meno trasporti, piu' truppe". Hard compra le truppe da sbarco solo in
    coppia con ogni trasporto nuovo (ProPurchaseAi, fase flotta): il `break` del tetto salta anche le truppe e i PU
    finiscono in aerei. Da correggere prima di riprovarla: al tetto comprare truppe in attesa (vedi `purchaseWaitingCargo`).
  - `precedenza_usa_ponte`: non aiuta. Truppe britanniche sul ponte 23 -> 12 per partita, USA in Europa R10 9,5 -> 3,8. Spenta.
  - Nella base: 55 sbarchi USA su 118 hanno al massimo 10 unita' (tenuti 47%, contro 74% da 11 in su) e solo 2 su 118
    hanno uno sbarco britannico sullo stesso territorio nello stesso round.
- TETTO CORRETTO (23/12, `ProTuning.maxWaitingCargo`): al tetto la fase flotta compra truppe per la costa fino a un carico pieno
  della flotta posseduta (Hard Beta invariata). ESITO T2 (run 51333525412 + 51342311261, 30 partite, semi 5529-5558, 0 errori),
  contro K1 sugli stessi semi: truppe 34% della spesa USA (K1 30%, tetto difettoso 17%), aerei 31% (25%, 46%); trasporti R8
  10,7 contro 18,0; truppe ferme in porto per turno di spola 8,2 contro 1,1; unita' USA sbarcate R1-12 32,0 contro 49,5
  (-17,5 +-8,6); USA in Europa occidentale R8 1,4 contro 6,1 (-4,7 +-2,5); vittorie 5 e 6 su 30 (non significative).
  Il tetto fisso a 10 e' SCARTATO: con 10 trasporti ne tornano circa 3 per turno. La leva resta spenta. Idea non ancora fatta: tetto
  legato alle truppe (un trasporto nuovo solo se sulla costa resta carico che quelli in arrivo non portano, altrimenti truppe).
- SPOLA SALTATA (23/12): `Spola.rischi` metteva due volte tra i difensori il trasporto campione quando era gia' nella zona; il
  calcolatore di battaglia lanciava un'eccezione e la spola di TUTTO il turno saltava, in silenzio (ProLogger.warn non arriva alla
  console headless). In K1: 28 turni su 66 dopo uno sbarco USA senza spola. Corretto (`Spola.difensori`, test), nuova riga
  `SPOLA_ERRORE`, e nelle partite automatiche gli avvisi dell'AI vanno nel log con `[AI WARN]`. Gli esiti "0 errori" di K1/TT/PU/T2 non
  vedevano queste eccezioni: quelle misure, tetto a 10 compreso, sono da rivedere. K2 = 30 partite, semi 5529-5558, contro K1.
- Aperto: stessa eccezione in `Impegno` (revisione degli attacchi forzati), 2 volte in 2 partite locali.
- ESITO K2 (run 51369448908, 30 partite, semi 5529-5558), spola senza turni saltati contro K1: turni dopo uno sbarco USA senza spola
  0 su 76 (K1 33 su 81); trasporti superstiti che ripartono con la spola il round dopo 90% (K1 49%); 0 SPOLA_ERRORE. Il gioco pero'
  NON migliora: carichi della spola per partita uguali, unita' USA sbarcate R1-12 39,9 (K1 49,5, SC 43,9), USA in Europa occidentale
  R8 3,4 (K1 6,1, SC 3,1), vittorie 2 su 30 (K1 6, SC 5). K2 e' peggio di K1 appena oltre il rumore e pari a SC. Al porto restano 1,1
  truppe per turno e 1,2 trasporti vuoti: il limite sono le truppe, non le navi ne' il ritorno.
- `Impegno`, revisione degli attacchi forzati: stessa eccezione dei doppi, 40 volte in 30 partite. Da correggere.
- Corretto (23/12) `Impegno.attaccanti`: un'unita' da sbarco presente in entrambe le liste contava due volte e la revisione degli
  attacchi forzati saltava. Leva nuova `tetto_truppe_usa` (spenta, in nessuna casella): la fase flotta di Hard compra un trasporto USA
  solo per le truppe che restano sulla costa dopo aver riservato il carico dei trasporti vuoti entro `passi_ritorno` (5) mosse dal
  porto; se non ne restano compra truppe (ProTuning.transportsFollowTroops / returningCargo). Gli ordini dei piani non sono toccati.
  Misura: K3 (sola correzione) e TR (correzione + leva), 30 partite l'una, semi 5529-5558. K3 contro K2 = correzione, TR contro K3 = leva.
- ESITO K3 / TR (run 51386364605, 60 partite, semi 5529-5558). Correzione (K3 contro K2): 0 eccezioni di `Impegno` (erano 40); unita' USA
  sbarcate R1-12 47,8 contro 39,9 (dentro il rumore), presenza in Europa occidentale R4-10 5,0 contro 3,7 (appena oltre), vittorie 7
  contro 2. Leva `tetto_truppe_usa` (TR contro K3): PEGGIO, resta spenta. Sbarcate 34,6 contro 47,8 (-13 +-9), Europa occidentale R10
  2,8 contro 9,2. Spesa USA R4-12 per turno: trasporti 7,9 (15,4), truppe 22,3 (21,0), aerei+navi 32,9 (27,0): i soldi tolti ai
  trasporti vanno ad aerei e navi, non alle truppe, e sulla costa restano 6,7 truppe per turno (1,1). Il collo di bottiglia e' la
  quota totale trasporti+truppe; una quota minima va data alle coppie truppe+trasporto, non alle sole truppe.
- FORZA STABILE USA (23/12, idea di Matteo), leva `forza_stabile_usa` (`ForzaStabile` + `forza-stabile.json`), solo USA; dal 24/12 nella casella "Alleati consigliati" (Matteo):
  - Acquisti: sostituisce tutti gli altri ordini USA (anche i bombardieri). Forza 64 PU (portaerei, 2 cacciatorpediniere, 2 caccia,
    incrociatore) nei round 1-3, 100 dal round 4 (+1 portaerei, +2 caccia); solo i pezzi mancanti, al massimo 20 PU per turno. Il resto
    in truppe e trasporti insieme (`coppie`: una nave solo se le truppe in costa superano i posti delle navi in porto, di ritorno e
    ordinate); prima le truppe nelle fabbriche USA fuori casa (Normandia, Francia del Sud, Italia). Gli acquisti si calcolano dopo le
    mosse simulate del turno: "truppe_in_costa" e' cio' che resta dopo il carico. Il tetto strategia 70% non vale per questi ordini
    (altrimenti il 30% finisce in navi di Hard) e Hard non compra navi sue.
  - Movimento: con truppe a bordo la forza resta fuori dalle mosse di attacco di Hard; in non combattimento, dopo le scorte minime, tutta
    la forza rimasta va al convoglio principale (appena sbarcato, o carico: vale nella sua zona di raduno, non nel porto di casa), o verso di lui; agli altri in pericolo la scorta minima; i caccia a terra salgono sulle portaerei.
  - Sbarchi: con la leva `sbarchi_esposti` non vale per gli USA; si sbarca se il nemico batte trasporti e scorta al massimo il 40%, salvo
    dopo l'attesa massima della rete (3 round). Ne' base ne' bersaglio sono fissati.
  - Registro (tipo `forza_stabile`): FORZA_STABILE_ACQUISTI, _SCORTA, _COPERTURA (minaccia e scorta per zona), _PRIMO_SBARCO (zone di
    partenza, bersaglio, perche').
  - Misura: FS = 30 partite, semi 5529-5558, contro K3 della run 51386364605.
- SCELTA DI BASE E BERSAGLIO oggi (verifica 23/12, 60 partite K2+K3): Gibilterra e Londra non hanno un valore proprio. Ogni zona di mare vale
  quanto il miglior bersaglio raggiungibile da li' il turno dopo; tra le prime si prende quella con rischio al massimo 40%. Ultimo
  raduno prima del primo sbarco: 104 33, 91 (Gibilterra) 16, 109 9, 124 1; primo bersaglio Normandia 34 su 59.
- ESITO FS (run 51451288900, 30 partite, semi 5529-5558, contro K3 della run 51386364605, media K3 -> FS, ± 95% sulle coppie):
  trasporti USA persi R1-12 10,8 -> 4,5 (-6,3 ± 3,1); persi dopo lo sbarco 33% -> 4%; terra comprata R4-12 20,9 -> 41,3 PU/turno, aerei e navi
  26,7 -> 6,9. Unita' sbarcate R1-12 47,8 -> 56,1 (+8,2 ± 10,1, non provato); USA in Europa occidentale R10 9,0 -> 6,9 (± 5,0, non provato);
  sbarchi tenuti 61% -> 56%; vittorie 7 -> 3 (non provato, ma nessun segno di miglioramento). La leva resta spenta.
  - Truppe ferme: circa 21 unita' USA in patria a R8-12 (K3: 9). L'acquisto conta 13 navi "in porto o di ritorno" (passi_ritorno 5) a R10-12, ma ne
    caricano circa 5 per turno: compra truppe per posti che arrivano piu' tardi.
  - Olanda: 58 sbarchi USA (K3: 12), 8 unita' di media, tenuti circa 1 su 4; ripresa prevista media 87%
    contando i rinforzi UK. Normandia: 53, 12,7 unita', tenuti 89%.
  - Primo bersaglio: Normandia 21, Olanda 6, Francia del Sud 2, Danimarca 1; raduno prima del primo sbarco 104 21, 91 6, 109 2, 119 1.
- FORZA STABILE, correzione (24/12, scelta del coordinatore in attesa di Matteo), stessa leva, configurazione FT:
  - Acquisti: contano solo i trasporti vuoti che arrivano in un porto di casa col movimento del loro prossimo turno (`Portata.movimento`, bonus
    delle basi compreso), non piu' quelli entro 5 mosse; le truppe in attesa comprendono quelle entro `distanza_casa` 4 via terra (Canada, Messico).
  - Sbarchi: con ripresa prevista oltre `soglia_ripresa` 50 il nodo e la presa per stallo diventano `RIPRESA` (riga FORZA_STABILE_RIPRESA) e non si
    fanno, neppure dopo un round di attesa; restano l'uscita dopo 3 round (`attesa_massima`) e le capitali. Parigi non ha costa: uno sbarco
    vicino che viene ripreso subito non serve a liberarla, quindi non e' un'eccezione. Dati FS: ripresa oltre 85% tenuti 18 su 63, fino a 30% 47 su 51.
- ESITO FT (run 51470796187, 30 partite, stessi semi, media K3 -> FS -> FT; ± 95% sulle coppie K3-FT):
  unita' USA sbarcate R1-12 47,8 -> 56,1 -> 68,8 (+21,0 ± 12,1); trasporti persi 10,8 -> 4,5 -> 6,0 (-4,8 ± 3,1); sbarchi tenuti il turno dopo
  61% -> 56% -> 77%, unita' per sbarco 12,5 -> 10,8 -> 16,3; Olanda 12 -> 58 -> 7 sbarchi; truppe USA in patria a R8 10 -> 21 -> 14.
  Vittorie 7 -> 3 -> 4 e presenza USA in Europa occidentale R4-10 5,0 -> 5,1 -> 4,9 (± 1,2): nessun miglioramento. La leva resta spenta.
  - Le truppe si consumano: dopo uno sbarco in Normandia (56, 16 unita' di media) gli USA in Europa occidentale sono 15,1 a fine round e 9,1 a
    quello dopo, anche se la Normandia resta alleata. Non ancora misurato quanto sia attacco USA e quanto contrattacco tedesco.
  - Convogli lasciati soli: tra le 5 battaglie piu' grandi di ogni partita, 8 (7 partite) distruggono navi USA nelle zone 113 (Baltico) e 125
    (Norvegia) senza perdite dell'Asse, con la forza a 104, 91 o 105. Da correggere: la forza deve coprire anche chi ha appena sbarcato la'.
  - Primo bersaglio: Normandia 22, Nord Africa 6, Norvegia 1, Italia del Sud 1; raduno prima del primo sbarco 104 24 su 30.
  - CORREZIONE (24/12): le unita' "sbarcate" contano anche gli sbarchi annullati dallo scramble. Nette: K3 42,1, FS 51,9, FT 54,9
    (FT-K3 +12,8 ± 9,3, non +21,0). Sbarchi annullati in 30 partite: 12, 9, 25.
- SCORTA CON LO SBARCO (24/12, stessa leva `forza_stabile_usa`, config FV): causa dei convogli soli a 113/125. La base aerea della Germania
  Ovest alza fino a 3 caccia contro i trasporti a 112 ("Scramble To Any Amphibious Assault"); la scorta partiva solo nel non combattimento,
  quindi battaglia navale di soli trasporti: sbarco annullato, ritirata carica in una zona vicina, scorta mandata a 112 (zona prevista).
  Da 112 in FT: 23 sbarchi su 29 annullati con vittoria prevista 100%.
  - `SbarcoConcentrato.Rischio`: `impegno` dimensiona la scorta anche contro lo scramble; `salpa` la muove nella mossa di combattimento prima
    dei trasporti (solo dove c'e' scramble); `intercettato` esclude il bersaglio se trasporti + scorta vincono meno di `soglia_scramble` (90).
    `scrambleNemico` usa il limite del TIPO di base aerea (il motore lo ripristina a inizio battaglia; quello dell'unita' e' un residuo).
    `nonCombattimento` manda la scorta dove i trasporti sono davvero.
  - Attacchi anfibi di Hard: `ProTuning.checksLandingScramble(ProData)` (default = versione con beta, Hard invariata), vero per gli USA con la leva.
  - `riepilogo.json`: `battaglie_usa` = tutte le battaglie con gli USA (TUV, stima, unita' prima/dopo), per dividere attacchi e contrattacchi.
- ESITO FV (run 51489666436, 30 partite, stessi semi, K3 -> FT -> FV): trasporti USA persi 10,8 -> 6,0 -> 2,8 (FV-K3 -8,0 ± 3,5); sbarchi
  annullati 12 -> 25 -> 4; unita' sbarcate nette 42,1 -> 54,9 -> 61,3 (+19,2 ± 10,2); USA in Europa occ. R10 8,9 -> 7,0 -> 12; vittorie 7 -> 4 -> 10.
  Matteo (24/12): la leva USA e' buona e finita; resta spenta finche' non dice di metterla nella casella.
  - Perdite USA a terra R4-12 (valore PU a partita): attacchi propri 64 (Asse 95), contrattacchi 78 (Asse 39). 102 difese su 158 sono di 1-3 unita';
    circa meta' delle perdite in difesa in territori senza sbarco in forza (Olanda, Francia del Sud). Proposta NON scritta, decide Matteo: dopo lo
    sbarco le truppe restano unite e prendono un vicino solo se lo tengono o se fa parte di un attacco piu' grande.
- QUOTA OVEST UK (24/12, Matteo: "per gli inglesi ok al 50%"), leva `quota_ovest_uk` spenta, in nessuna casella: `QuotaOvestUk` +
  `quota-ovest-uk.json`. Meta' dei PU inglesi, prima degli altri ordini, in truppe a Londra e trasporti (`ForzaStabile.coppie`: trasporto solo se
  le truppe in attesa, tolta la guarnigione di 5, superano i posti sulle navi che tornano in tempo). L'altra meta' resta alle regole di prima.
  Prima (FV): terra 5-7 PU su 33 nei R3-6, il resto navi (spesso una portaerei a turno) e bombardieri. Registro `QUOTA_OVEST_ACQUISTI`.
  Misura: QK (solo inglesi) e QU (inglesi + USA) contro K3 e FV, stessi 30 semi: Matteo vuole sapere se insieme rendono piu' della somma.
  Prova locale (5530, 5536, R8, con la leva USA): inglesi in Europa occ. 16 e 24 (media FV 4,2). Effetto collaterale: i bombardieri obbligatori
  di bombardamento_germania saltano spesso, perche' l'altra meta' la spende prima la difesa di Hard.
- ESITO QK/QU (run 51522920238, 60 partite; K3 / FV / QK / QU): sbarcate nette USA+UK R1-12 65 / 86 / 79 / 92; USA+UK in Europa occ. R8 5,5 / 9,4 /
  8,6 / 13,1 (interazione +0,7 ± 6,1: circa la somma, non di piu'); trasporti USA persi 10,8 / 2,8 / 7,7 / 6,7; Egitto Asse R8 30 / 27 / 23 / 53%;
  vittorie 7 / 10 / 6 / 6 (non provato). Gli inglesi rinforzano nello stesso round il 25% (FV) / 38% (QU) degli sbarchi USA, ma arriva solo
  il 15-19% delle truppe che gli USA contano (`sbarchi` del riepilogo conta solo la terra nemica, `sbarchi_rinforzo` il resto); trasporti UK R8 8,4, fermi 4,7;
  sbarchi UK 5,6 unita' di media, 55% tenuti. Proposto a Matteo: leva USA nella casella Alleati; 50% UK spento finche' non c'e' uno sbarco comune
  (gli USA scelgono contando le truppe UK che arrivano, gli UK sbarcano li' nello stesso round). Matteo, 24/12: si' alla leva USA nella casella.
- SBARCO COMUNE (24/12, Matteo), leva `sbarco_comune` spenta, in nessuna casella: `SbarcoComune` + `sbarco-comune.json`. Gli UK, prima dei
  loro sbarchi e degli attacchi di Hard, riservano (`Stato.comuni`) la scorta minima per i trasporti USA esposti (nemico > 40%) e le truppe che
  raggiungono UNO sbarco USA del round; le muovono all'inizio del non combattimento (scorta, poi truppe). Sostituisce `ponte_concentrato`
  quando e' accesa. Gli USA contano le navi UK che arrivano (`scortaInglese`), mai contro lo scramble. Registro `SBARCO_COMUNE_*`.
  Trappola: `populateEnemyAttackOptionsOfEveryEnemy(cleared, check)` toglie dagli attaccanti le unita' nemiche ferme nelle zone `cleared`:
  passare come sgombre solo zone senza nemici. Misura: SB contro QU (run 51522920238), stessi 30 semi.
- ESITO SB (run 51553683079, 30 partite; FV / QU / SB): truppe UK contate dagli USA e arrivate 15 / 19 / 60%; sbarchi USA rinforzati nello stesso round
  25 / 38 / 54%; rinforzi UK R1-12 16 / 17 / 30 (provato), ma sbarchi UK propri 25 / 33 / 23 (contro QU provato); USA+UK in Europa occ. R8 9,4 / 13,1 / 14,1
  (SB-QU +1,0 ± 6,2, non provato); sbarchi USA ancora alleati il round dopo 90 / 84 / 85%; trasporti USA persi 2,8 / 6,7 / 4,1; vittorie 10 / 6 / 7
  (non provato); Egitto Asse R10 10 / 36 / 37% (costo del 50% UK, SB-FV provato). Dei 125 convogli USA esposti gli UK ne coprono 68.
  Il limite e' dopo lo sbarco: Normandia presa con gli UK, alleata al 91% dopo 1 round, 66% dopo 2, 46% dopo 3; truppe USA+UK in Europa 35 -> 20.
  Leva spenta. Proposto a Matteo: tenere e alimentare la testa di ponte (truppe unite, convogli successivi li'), prima di altre leve.
- TIENI TESTA (24/12, Matteo: provarla da sola e in combinazione), leva `tieni_testa` spenta, in nessuna casella, USA e UK: `TieniTesta` +
  `tieni-testa.json`. Causa misurata in SB: 46 teste di ponte perse su 98 difese da 1-3 unita' (27 sbarcate in media) e 2 unita' USA di rinforzo in
  30 partite. Prima degli sbarchi si riserva la guarnigione minima (ripresa Asse <= 50%), avanza solo il resto; se non basta i trasporti in portata
  la rinforzano; se nemmeno cosi' regge restano tutte unite finche' prenderle costa al nemico >= 50% di quanto distrugge. Id in
  `ReteSbarchi.Stato.tenuta`, fuori da sbarchi, convergenza e attacchi di Hard. Prima versione senza "unite": quasi inattiva, perche' la stima conta
  tutte le unita' nemiche in portata. Prova locale (R9, USA+UK in Europa): 73 / 74 / 27 contro 23 / 3 / 0. Misura: TU, TQ, TS contro FV, QU, SB.
- ESITO TIENI TESTA (run 51585940398, 90 partite; media delle tre coppie, con - senza): USA+UK in Europa occ. R8 +8,9 ± 3,6 (9,4 -> 17,4; 13,1 -> 19,1;
  14,1 -> 26,9), R12 +16,9 ± 12,1, tutti provati; tedeschi a ovest R8 +8,9 ± 3,8; rinforzi USA a terra alleata 1 -> 15; teste di ponte perse con 1-3
  difensori 112 su 263 -> 50 su 178. Ma Parigi alleata almeno una volta dopo R2 80 / 57 / 50% -> 43 / 37 / 33% (-24 ± 12 punti, provato), TUV tedesco R10
  +39 ± 35, sbarchi netti -18 ± 9, vittorie 10 / 6 / 7 -> 7 / 5 / 7 (non provato), Normandia tenuta a +3 round +11 ± 18 punti (non provato).
  Causa: nelle forze USA da 15 o piu' unita' il 71% resta di guardia; le truppe si ammassano e non avanzano. Interazione: il guadagno in truppe
  e' piu' alto con tutte le leve (TS-SB +12,8), non provato che sia diverso dagli altri. Leva spenta. Manca l'avanzata in massa: attaccare insieme il
  vicino di valore quando la forza vince e poi regge li'. Decide Matteo.
- PORTO USA, MIX E TRASPORTI (24/12, Matteo: "come mai cosi' tante unita' in patria", "fanteria e carri"), tre leve spente, in nessuna casella, solo con
  `forza_stabile_usa` (`ForzaStabile`, `forza-stabile.json`). DIFETTO TROVATO: un sottomarino tedesco in 101 Sea Zone chiude il porto (`libera` scarta la zona,
  la spola non carica), affonda ogni turno i trasporti appena piazzati (senza scorta) e la forza stabile, in mare coi convogli, non torna: 30 partite su 180
  (run FV-TS), 5-7 trasporti persi e circa 5 ricomprati a turno, 1 vittoria su 30 contro 40 su 150. `porto_sicuro_usa`: navi nemiche entro 3 zone
  da casa = cacciatorpediniere di guardia (una in piu', massimo 3), fuori dalla forza, liberi di attaccare se il porto e' occupato.
  `fanteria_carri_usa`: truppe solo fanteria e carri (prima 5,4 fanti, 2,6 artiglierie, 1,3 carri a turno). `trasporti_ritorno_usa`: l'acquisto conta tutti i
  trasporti vuoti entro 6 zone (47% degli ordini in TS partiva con meno di 5 navi vicine e 9 vuote in viaggio). `trasporti_inattivi` = vuoti a fine turno, anche
  in viaggio: fermi davvero tutto il turno 0,2-0,4 USA, 1 UK. Giro completo USA circa 5 turni. Misura: TP, TC, TR contro TS.
- ESITO TP/TC/TR (run 51637548848, 90 partite): porto sicuro: partite bloccate 6 -> 1 / 0 / 0 (1 su 90 contro 30 su 180), truppe e vittorie invariate (7 -> 7). Fanteria e carri: carri a
  bordo 16 -> 37%, truppe in Europa e vittorie senza differenze provate (7 -> 5). `trasporti_ritorno_usa` PEGGIORA: trasporti R10 23 -> 19, truppe in patria 12,5 -> 16,3, USA+UK in Europa
  R4-10 -3,6 ± 3,2, Parigi 33 -> 13% (provati), vittorie 5 -> 2 (non provato): scartata, le navi in piu' servono a coprire le ondate dei convogli.
  PERCHE' `trasporti_ritorno_usa` peggiora: conta come posti di oggi navi che arrivano in 1-3 turni. Dove cambiava l'acquisto: 23 unita' da portare, 23 posti contati,
  caricate 6,6 / 9,0 / 6,8 nei tre turni dopo, mentre se ne comprano altre 8 a turno (coda in costa R6-12 7,5 -> 12,4, caricate 8,4 -> 7,4, provati). Giro completo circa 5 turni:
  8 truppe a turno = circa 20 navi, quasi meta' sempre vuote in viaggio. CORRETTA (24/12, chiesto da Matteo), stessa leva: `trasportiPerTurno` conta ogni
  nave nel turno in cui torna (1-3), contro truppe in attesa + quelle comprate intanto; nave nuova se dal secondo turno i posti non bastano. Misura: TN contro TC.
- CASELLA (24/12, Matteo): `porto_sicuro_usa` e `fanteria_carri_usa` in "Alleati consigliati" (chiave di profilo `porto_truppe_usa`).
- AVANZATA IN MASSA (24/12, approvata da Matteo), leva `avanzata_massa`, spenta, in nessuna casella (`AvanzataMassa`, `avanzata-massa.json`), USA e UK. Combattimento, prima di
  TIENI TESTA e di Hard: tutte le truppe che arrivano via terra su un bersaglio (valore >= 20, almeno 8 unita', 2 di guardia in ogni territorio lasciato) piu' gli aerei che possono
  tornare, se vittoria >= 75% e poi la ripresa e' <= 50% o costa al nemico >= 50%. Non combattimento: chi e' rimasto dietro raggiunge la forza avanzata, anche dell'alleato,
  se cosi' regge. Nella tenuta degli USA contano anche le truppe inglesi che possono seguire (muovono prima dell'Asse). Al massimo un attacco a turno. Registro AVANZATA_ATTACCO / RINUNCIA / SEGUE / NON_SEGUE.
- ESITO MA/TN (run 51661699242, 60 partite, contro TC): AVANZATA: attacca in 24 partite su 30, Parigi alleata a R10 0 -> 24% (±17, provato), liberata 33 -> 57% (al limite), vittorie
  5 -> 7 (non provato). Difetto: gli USA contano gli inglesi che possono seguire, ma se quelli attaccano altrove il posto si perde (8 su 12 con dato, contro 0 su 14 quando seguono).
  Corretto: AVANZATA_ATTESA, gli inglesi tengono fuori dagli attacchi le truppe che servono alla forza USA e la raggiungono dopo; misura MB contro MA e TC.
  ESITO MB (30 partite, commit b2d9784): posti persi al turno dopo l'avanzata, sui casi con dato: 19 su 85 (MA) -> 8 su 93 (MB); inglesi che attaccano altrove 8 su 12 -> 0 su 7.
  Parigi alleata a R10 24% -> 21% (TC 0%, provato), liberata 57% -> 53%, truppe in Europa uguali, vittorie 7 -> 6: la coordinazione funziona, le vittorie non cambiano.
- MOSCA DECIDE (24/12, 180 partite FV-MB): Mosca dell'Asse a R10 = 1 vittoria alleata su 86, russa = 41 su 94. Con almeno 10 unita' USA+UK in Europa occidentale a fine R5
  Mosca cade entro R10 nel 34% (31/90), con meno nel 61% (55/90); russi uguali a R5, tedeschi a est 56 contro 65. Il Cairo cade a R1-2 in 166 su 180 e non decide.
- SBARCO PRESTO (25/12, Matteo), leva `sbarco_presto`, spenta, in nessuna casella (`SbarcoPresto`, `sbarco-presto.json`), USA e UK. Causa del ritardo (90 partite TC/MA/MB, 41 sotto le
  10 unita' a R5): in 19 la flotta USA carica e' ferma in porto a R4, perche' `raduno` con la rete ordina le zone per valore e sceglie una zona a due turni (109, 92), e le tappe
  (`Spola.rischi`) sono lette senza la scorta: tutte rischiose; in 11 la Normandia si prende ma non si tiene e in 8 di queste lo sbarco dopo l'attesa va in Africa o Norvegia.
  La leva: (1) `Raduno.vicine`: prima le zone che almeno meta' dei carichi raggiunge nel turno, se con la scorta reggono (soglia_scorta), ordinate per il miglior
  bersaglio che il carico batte oggi (TUV; senza, la flotta andava a 123 e 118, da cui si vede solo la Germania Ovest); se nessuna regge, come prima;
  (2) prima dell'attesa massima della rete niente sbarco dopo l'attesa su territori senza valore di rete. Nel RADUNO: `sbarco_presto_tappa`, `zona_piu_utile`.
  Nota: `sbarchi_esposti` (19/12, nei consigliati) per gli USA non ha piu' effetto con `forza_stabile_usa` (`ignore` richiede `!coperti`). Misura: SP contro MB.
  ESITO SP (30 partite, commit 6f2fffc, run 51753098885; MB / SP): flotta USA ferma in porto a R4 6 / 0 (provato); sbarchi USA grossi in Africa o Norvegia R4-6 6 / 0; almeno 10
  unita' a ovest a fine R5 16 / 16 (l'obiettivo NON e' raggiunto); Mosca caduta entro R10 15 / 13, mai caduta 4 / 9, vittorie 6 / 9 (nessuna delle tre provata); trasporti USA persi
  R8 0,6 / 1,0 (non provato). Primo sbarco grosso (>= 5 unita') SP: 25 a nord (Mosca entro R10 12, vittorie 7), 5 nel Mediterraneo (1, 2).
  Il blocco si e' spostato: in 7 delle 14 partite SP in ritardo (2 di 14 in MB) la flotta e' davanti alla costa a R5 con 9-11 unita', batte almeno un bersaglio
  in Europa ma non sbarca perche' da sola non lo terrebbe (Asse in portata 16-28 unita'); inglesi a ovest a R5: 0 in 6 casi su 7. Leva spenta, decide Matteo.
  `trasporti_ritorno_usa` corretta (TN): coda in costa 7,5 -> 5,6 (provato), caricate e truppe in Europa uguali, vittorie 5 -> 6: nessun effetto
  misurato; Matteo la vuole nella casella (24/12, conto esatto): dentro `porto_truppe_usa`. MB (run di b2d9784) gira ancora senza.
  Con tutte le leve le vittorie alleate (5-7 su 30) non superano quelle della sola leva USA (10 su 30, FV).
- SPIAGGIA COMUNE (25/12, Matteo), leve `spiaggia_r5` e `spiaggia_r6`, spente, in nessuna casella (`SpiaggiaComune`, `spiaggia-comune.json`; accese insieme vale il round piu' alto). Prima del round
  dell'appuntamento gli USA non sbarcano (`SbarcoConcentrato.combattimento`: niente sbarchi in forza ne' dopo l'attesa, resta il raduno); gli inglesi dal round 2 portano la quota ovest dal 50 all'80%
  finche' non hanno 12 truppe e 6 trasporti e tengono a casa truppe e trasporti entro 4 zone (`tenute`, ids in `st.comuni`; `versoCasa`: tornano per zone sicure, i vuoti accanto a truppe oltremare restano alla spola, che li carica). La preparazione finisce quando gli USA
  sbarcano almeno 4 unita' o 2 round dopo la data. Richiede `quota_ovest_uk` e `sbarco_comune`. Righe `SPIAGGIA_COMUNE_ATTESA` / `_PREPARA`.
- AEREI SULLA SPIAGGIA (25/12, Matteo), leva `aerei_spiaggia`, spenta, in nessuna casella (`AereiSpiaggia`, `aerei-spiaggia.json`), UK e Francia. Prima: `ReteSbarchi.rinforzi` e `TieniTesta` non contano
  aerei; gli inglesi ne hanno 2-3, nei round 2-3 in Canada, Islanda, Congo. Ora: gli USA contano caccia e tattici alleati che arrivano (`previsti`, solo se le truppe non bastano); nel combattimento il
  minimo che fa reggere la testa resta fuori da Hard (`riserva`); nel non combattimento atterrano; con la spiaggia comune in preparazione aspettano a casa e il UK compra 1 caccia per turno fino a 4.
  Monitor: `round[].aerei` (posizioni e attacchi di USA, UK, Francia). Prove S5 / S6 / SA contro SP (run 51753098885), semi 5529-5558.
  ESITO (90 partite, commit dfe64b2, run 51784043809; SP / S5 / S6 / SA): sbarco USA nel round della data 24, 23, 29 partite su 30 (S5, S6, SA), 10,6 / 11,7 / 11,9 unita'; inglesi (>= 6 unita') nello stesso
  round 7 / 16 / 14. Truppe USA+UK a ovest a R7 14,8 / 15,0 / 23,4 / 22,6 (S6 e SA provati), a R8 21,3 / 18,6 / 24,8 / 30,8 (SA provato). Mosca caduta entro R8 9 / 9 / 10 / 9, entro R10 13 / 14 / 16 / 12,
  prima o poi 21 / 23 / 26 / 25; vittorie 9 / 8 / 6 / 6: nessuna differenza provata, nessun miglioramento. Parigi alleata entro R8 1 / 0 / 6 / 1. Aerei (SA, R6-8): 105 stime di spiagge che non reggono, 41 reggono con gli aerei.
  Mosca si decide prima dello sbarco: dove cade entro R8 i tedeschi a est a R5 sono 66-73 (53-67 altrove) e i russi scendono da 57-65 a 38-50 tra R5 e R6. S5 da scartare (a R5 gli inglesi hanno 3,4 trasporti vicini in media).
- SBARCO INGLESE AL ROUND 4 (25/12, Matteo), leva `sbarco_uk_r4`, spenta, in nessuna casella (`SbarcoUk`, `sbarco-uk.json`), base SP. Acquisti UK per round (quota e unita' nel JSON), R4 sbarca solo il Regno Unito
  dove la spiaggia regge il contrattacco (truppe + caccia francesi: gli aerei inglesi NON atterrano su cio' che hanno appena conquistato); gli USA si radunano un turno e dal R5 rinforzano. Trasporti del R2 in Canada e, se
  il porto e' chiuso, a Londra (`Mandatory.factory` accetta ora "prima|seconda"): senza indicazione l'AI li metteva in Sudafrica. Prove sul PC, 8 round, semi 5529/5530/5546: sbarco a R4 in 2 su 3 con 12-13 unita'.
  ESITO UK (30 partite, run 51823925387, commit fea991b) contro SP: nessuna differenza provata. Vittorie 7 / 9, Mosca caduta entro R10 13 / 13, USA+UK a ovest a R6 15,7 / 11,8, a R8 21,0 / 21,3; tedeschi a ovest a R8 42,6 / 35,0 (provato).
  Al R4 sbarca in Europa (>= 5 unita') solo in 9 su 30, in 5 va in Marocco o Algeria (difetto: vanno escluse), in 16 no: quasi sempre 0-6 truppe caricabili e la spiaggia non regge.
- ALLA MATTEO (25/12, dalla partita vinta il 12/12), due leve spente, in nessuna casella, provate insieme:
  `fronte_russo_usa` (`FronteRusso`, `fronte-russo.json`): il primo sbarco USA va su una costa a <= 3 passi dalle citta' originarie dell'alleato a est; premio per vicinanza in `ReteSbarchi` e `AvanzataMassa`; poi la forza
  prosegue unita nella mossa non di combattimento; trasporti esposti accettati fino al 60% e ripresa stimata fino all'80% solo per quello sbarco. Conta solo la costa piu' vicina a casa per mare (senza: meta' delle partite finiva nel Mediterraneo verso Romania e Jugoslavia); se e' gia' alleata o dopo il round 5 gli USA sono liberi. Riga FRONTE_RUSSO_NESSUNO_SBARCO = perche' ogni costa e' stata scartata.
  `egitto_uk` (`EgittoUk`, `egitto-uk.json`): R1 le truppe vicine in Egitto e fabbrica li' (sempre), poi 3 fanti a turno finche' non ci sono truppe di terra dell'Asse entro 2 passi, con guarnigione minima. Gancio
  `ProTuning.orderedFactory` (vuoto = Hard). ATTENZIONE: l'acquisto di Hard e' pianificato su una copia dopo un turno simulato, dove le truppe si sono gia' mosse: le stime vanno preparate prima (`EgittoUk.prepara`).
  Attenzione anche: Neutral_Axis risulta in guerra con gli Alleati ma non attacca: filtrare con `ProPlusSettings.allianceOf`.
  Prove 30 partite: UK (run 51823925387) e AM (run successiva) contro SP (run 51753098885), semi 5529-5558.
  ESITO AM (30 partite, commit 96dc630) contro SP: Egitto alleato a fine R4 24 / 8, ma nessun beneficio: vittorie 4 / 9, Mosca entro R10 17 / 13 (non provati). Tedeschi a est a R6 67 / 56 e a ovest 12 / 21 (provati), USA+UK a ovest a R5 5,6 / 10,4 (provato; UK 0,3 / 4,1).
  USA in Norvegia come primo sbarco in 17 su 30 (15 al R5), Finlandia entro R7 in 10, Carelia o Vyborg al R7 in 5, poi si fermano (`non_regge`): Leningrado non e' liberata. La Norvegia non richiama i tedeschi a ovest. Le due leve sono state misurate solo insieme.
- SBARCO UK R4, versione 2 (25/12 sera, commit 2c5d70e): Matteo tiene l'Egitto e vuole piu' truppe al R4. `CoperturaUk` (blocco `copertura` di `sbarco-uk.json`): stato preso prima dell'acquisto simulato (`prepara`); porto di Londra
  che regge, navi comprate solo sulla minaccia reale (al massimo 2 per turno), caccia e navi in patria, trasporti dal Canada se Londra non regge, spiagge africane escluse. Tre versioni, 3 partite sul PC ciascuna: nessuno
  sbarco al R4. Tolti 9 PU a turno per l'Egitto si comprano circa 2 trasporti per turno e una parte e' affondata: al massimo 3 trasporti pronti, spiaggia ripresa.
- SBARCO INSIEME (25/12 sera, Matteo), leva `sbarco_insieme_r5`, spenta, in nessuna casella (`SbarcoInsieme`, blocchi `insieme` e `round_insieme` di `sbarco-uk.json`). Ripara `spiaggia_r5`: gli inglesi si preparano come
  `sbarco_uk_r4` con un turno di trasporti in piu' e non sbarcano da soli; gli USA dal R5 (attesa massima 1 round) sbarcano solo dove la spiaggia regge con le truppe inglesi che seguono nel round. Riga `SBARCO_INSIEME_SPIAGGE`.
  Richiede quota_ovest_uk, sbarco_comune, tieni_testa. PC, 6 round, semi 5529/5530/5546 (con egitto_uk): inglesi >= 6 unita' nello stesso round 3 su 3 (R5, R6, R5), Normandia alleata a R6 3 su 3, Mosca caduta al R6 nella 5546.
  I semi non rigiocano la stessa partita: altre 4 partite di prova, sbarco al R5 in 2, nessuno entro R6 in 2 (inglesi con 2-4 unita' pronte, nessuna spiaggia regge: gli USA aspettano).
  `EgittoUk.presa` corretta: i territori accanto con truppe nemiche non vanno dati per liberati a `populateEnemyAttackOptionsOfEveryEnemy`, altrimenti quelle truppe non contano fra gli attaccanti (guarnigione troppo piccola; valeva anche nella prova AM).
  ESITO (240 partite, commit 3839224, run 51861227073, semi 5559-5638; BA / I5 / IE = base SP, + sbarco_insieme_r5, + egitto_uk): vittorie 18 / 22 / 26 su 80 (non provato), Mosca caduta entro R10 37 / 25 / 37 (al limite, non provato).
  Inglesi >= 6 unita' con gli USA al R5 4 / 37 / 25 (provato); USA+UK a ovest a R6 12,7 / 21,5 / 14,0 (I5 provato), a R10 28,3 / 25,3 / 27,4 (vantaggio svanito); tedeschi a est a R6 57,8 / 50,7 / 55,9 (I5 provato).
  Egitto alleato a fine R8 50 / 30 / 65; egitto_uk toglie trasporti agli inglesi (R5 7,9 / 6,7 / 5,0). I5: vinte 18 su 37 quando gli inglesi arrivano al R5, 4 su 43 altrimenti; in IE 8 su 25 contro 18 su 55 (nessun legame): solo un indizio.
  Dopo il R8 la testa di ponte ristagna: USA+UK a ovest circa 25, tedeschi a ovest da 41 (R8) a 49 (R12), con 12-14 unita' USA in patria e 12-18 in mare. Prossimo punto da capire: alimentazione della spiaggia R7-R12.
  CAUSA (I5, 80 partite): NON truppe ferme. Quelle in mare a fine round sono in viaggio (circa 3 su 4 sbarcano il round dopo), quelle in patria in gran parte appena comprate. (1) Buco a R6-R7: USA sbarcano 3,7 e 4,1 unita', poi 7,6-10,6; a R4+R5 su 120 PU 36 forza stabile, 53 trasporti, circa 31 truppe.
  (2) TieniTesta non conta gli inglesi che sbarcano dopo: su 79 "non_regge" in Normandia (R6-R11) persa entro il round dopo 6 volte su 30 se sbarcano >= 6 inglesi, 28 su 41 se nessuno. (3) Gli sbarchi USA altrove pesano poco: spostarli porta difensori/asse in portata sopra 0,7 in circa 5 perdite su 82.
  Proposta (in attesa di Matteo): forza piena rimandata al R6 (perdite rimpiazzate), inglesi contati in TieniTesta.
- SCORTA SULLA MINACCIA (26/12, Matteo), leva `scorta_minaccia_usa`, spenta, in nessuna casella, vale solo con forza_stabile_usa (`ScortaMinaccia`, `scorta-minaccia.json`). Da 1891 raduni USA (R4-R12, 240 partite): scorta minima che regge in UN punto
  16 PU di mediana, 36 nel 90% dei casi, 52 nel 95%, 64 nel 97%; in mare ce n'erano 100-124. Regole: (1) minimo = numero di aerei + PU di navi di tipi estratti a caso, sempre rimpiazzato; fino al R5 ridotto (2 caccia, 28 PU di navi), dal R6 la
  quota di Matteo (2 caccia, 2 tattici, 3 bombardieri, 44 PU di navi; 4 aerei imbarcati = 2 portaerei), al massimo 27 PU a turno; (2) sopra il minimo si compra solo cio' che manca perche' OGNI punto con trasporti regga (sbarco, ritorno, porto; una nave copre
  un punto solo, il fabbisogno e' la somma), stato preso in `prepara` prima dell'acquisto simulato; (3) nei movimenti i vuoti di ritorno contano come punti (prima, con un convoglio carico, erano ignorati: 9 affondati da un sottomarino) e, se scoperti, si uniscono a un punto coperto;
  (4) TieniTesta conta gli inglesi che possono sbarcare dopo; (5) i caccia sulle portaerei atterrano sulla spiaggia se la fanno tenere e le navi reggono senza (`cacciaLiberi`). Riga: `scorta_minaccia` in FORZA_STABILE_ACQUISTI.
  PC, 8 round, semi 5559-5561: con la quota intera entro il R3 (75 PU su 105) 3-4 trasporti a fine R3 invece di 8-10 e sbarco del R5 in 1 su 3; con la quota in due tempi 9-10 trasporti, sbarco USA (11-14 unita') e inglese (10-12) al R5 3 su 3, nessun trasporto USA
  affondato, USA a ovest a R8 14/20/30 (I5, stessi semi: 13/0/1). Tre partite: controllo della logica, non misura. Da guardare: dal R6 8-16 trasporti USA inattivi su 17-22 (piu' trasporti che truppe).
- BOMBARDIERI SEMPRE (26/12), leva `bombardieri_sempre`, spenta, in nessuna casella (`BombardieriSempre`): forza_stabile_usa e quota_ovest_uk avevano spento di fatto gli acquisti di bombardamento_germania (da circa 22 bombardieri a partita a poco piu' di 1).
  Dal R6 al massimo 1 a turno per nazione; con scorta_minaccia_usa vale solo per gli inglesi (gli USA hanno i loro nella quota). Non ancora provata.
  ESITO scorta_minaccia_usa (E1, 30 partite, commit 0350047, run 51920340649, semi 5559-5588, contro I5 80 partite): vittorie 30% / 28% (nessuna differenza), trasporti USA a R5 19,2 / 15,5, scorta comprata a R4-5 0,5 / 17,9 PU a turno, USA+UK a ovest a R8 25,5 / 25,4,
  russi a R8 50 / 38 e Mosca caduta entro R8 7% / 21% (oltre l'errore, ma su molte misure e senza spiegazione), a fine partita 70% / 76%. Quota dal R6: 20,5 contro 3,8 PU a turno (4,8 bombardieri comprati a partita). Trasporti USA persi entro R12 4,4 / 3,4 (non provato):
  83 su 132 in zone che nemmeno tutta la scorta disponibile copre, dove `scorta` non manda niente (tutto o niente) e un solo aereo li affonda, quasi sempre 110 e 112 Sea Zone. Trasporti vuoti: quasi tutti in spola; fermi davvero 3-4 su 19 a R5-R7, circa 1 dopo.
  ESITO bombardieri_sempre (B1, 30 partite, commit c7373c3, run 51936325555, semi 5559-5588, contro I5 80 partite): resta spenta. Incursioni sulla Germania R6-14 10,2 / 3,7, riparazioni tedesche 55 / 21 PU, ma PU USA in aerei 102 / 20 e in terra 299 / 392; vittorie 23% / 28%, Mosca caduta entro R10 37% / 31% (non provato).
- SCORTA, CORREZIONI (26/12 pomeriggio): (1) `parziali` in `SbarcoConcentrato.accompagna`: dove la scorta contro l'attacco pieno non basta, scorta contro la sola incursione (i 2 pezzi migliori senza truppe, `incursione` nei dati); in 6 partite di controllo (SP, SQ) 11 casi e nessuna nave mandata: non libere o insufficienti, conta poco.
  (2) `ScortaSbarco.candidati`: una battaglia lascia le navi a movimento -1, quindi quelle gia' nella zona di sbarco non contavano come scorta (scorta_basta false con due portaerei accanto); con la leva ora contano se sono gia' li'. Zone di sbarco coperte 7 su 7 (prima 6 su 7). I conti di E1 sui punti "scoperti" subito dopo uno sbarco sono quindi gonfiati.
- MOSCA (analisi 26/12, 190 partite BA/I5/E1): nelle 49 vittorie la Russia e' uguale fino a R3, poi al R5 attacca con 12,4 unita' contro 6,7; con almeno 8 attaccanti al R5 vittorie 36%, sotto 16%. 40 assalti riusciti a Mosca (78 partite PC): in media 30 unita' veloci, 8 lente, 3 aerei; in 8 su 40 ogni confinante dell'Asse era riprendibile al 90%+, in 28 uno aveva un gruppo forte.
- CHIUDI STRADA (26/12, Matteo), leva `chiudi_strada`, spenta, in nessuna casella, solo Russia (`ChiudiStrada`, `chiudi-strada.json`): Hard passa i territori che attacca come `clearedTerritories`, cioe' strada libera per i carri, e in `removeAttacksUntilCapitalCanBeHeld` toglie l'attacco. Con la leva, dopo le mosse di Hard, si provano le combinazioni dei confinanti dell'Asse della capitale,
  ognuno preso col minimo di truppe (85%), truppe contate come perse; si esegue se la vittoria nemica sulla capitale scende di almeno 15 punti (da almeno 25%), contando il rischio di fallire e che l'Italia, che gioca prima della Germania, riapra la strada. Righe `chiudi_strada`: STRADA_NIENTE / RINUNCIA / CHIUSA / ESITO / ERRORE. Tipi e codici nuovi del registro vanno aggiunti a `TIPI` e `MOTIVI` di `RegistroDecisioni`, altrimenti la riga si perde in silenzio.
  ESITO E2 (scorta corretta, 30 partite, commit 4a7175a, run 51952097096, semi 5559-5588; BA 80 / I5 80 / E1 30 / E2 30): vittorie 23 / 28 / 30 / 30%, sbarco insieme entro R5 5 / 46 / 50 / 60%, USA+UK a ovest a R8 18,7 / 25,4 / 25,5 / 29,8, trasporti USA persi entro R12 3,0 / 3,4 / 4,4 / 2,7,
  Egitto alleato a R8 63 / 38 / 53 / 50%, Mosca caduta entro R10 46 / 31 / 17 / 30%: il calo di Mosca visto in E1 non si ripete. E2 contro I5: nessuna differenza oltre l'errore. In E2 vittorie 9 su 18 con lo sbarco insieme entro R5, 0 su 12 senza (legame, non causa).
- CASELLA (26/12, Matteo): in "Alleati consigliati" le sette leve dello sbarco USA e UK (`Stratega.SBARCO_USA_UK`: quota_ovest_uk, sbarco_comune, tieni_testa, avanzata_massa, sbarco_presto, sbarco_insieme_r5, scorta_minaccia_usa), chiave di profilo `sbarco_usa_uk` (i profili salvati con la casella accesa la ricevono da soli). Da qui in poi le prove con `--profilo-caselle Allies=si` le hanno gia'.
  CHIUDI STRADA, prime 3 partite (CS, semi 5560/5565/5570): un intervento (5570 R6: 8 unita', 29 PU, vittoria nemica su Mosca 100 -> 19%, al R7 la Germania non arriva a Mosca, che regge fino a R10). Difetto corretto: non contava le truppe comprate da piazzare (`AbstractProAi.getUnitsToPlace`), vedeva 100% prima e dopo e rinunciava. Le prove fatte sono in `prove` della riga STRADA_RINUNCIA.
  ESITO chiudi_strada (CS, 30 partite, commit d493df4, run 51964177778, semi 5559-5588, contro E2): 14 interventi in 12 partite, 12 volte almeno un territorio preso e mai Mosca caduta al turno tedesco subito dopo; ma vittorie 27 / 30%, Mosca caduta entro R10 40 / 30%, a fine partita 77 / 70% (nessuna differenza provata).
  Ritarda ma non salva: resta spenta. In 137 turni su 218 non c'era nessuna strada da chiudere, in 42 chiudere non bastava.
  ESITO egitto_uk con le sette leve (EG, 30 partite, commit f7f0d0c, semi 5559-5588, contro E2): Il Cairo perso entro R8 27 / 90%, ma USA+UK a ovest a R6 17,3 / 23,3 e a R8 18,5 / 29,8 (oltre l'errore), Mosca caduta entro R10 60 / 30% (oltre l'errore), vittorie 23 / 30% (non provato). Resta spenta.
- EGITTO LEGGERO (26/12, Matteo), leva `egitto_leggero`, spenta, in nessuna casella, vale solo con egitto_uk: fino a `leggero_fino_round` (5) la base compra solo i fanti (0-3) senza cui l'Asse la prende oltre `soglia_guarnigione`; stima fatta in `preparaLeggera` prima dell'acquisto simulato. Riga EGITTO_LEGGERO. Non ancora provata.
- RIENTRO NORD (26/12, Matteo), leva `rientro_nord`, spenta, in nessuna casella, solo Russia (`RientroNord`, `rientro-nord.json`). Da 106 partite PC: Finlandia presa entro R5 -> Mosca caduta entro R10 31 su 55, non presa 11 su 51. Finche' il TUV di terra nemico entro 4 passi supera quello nostro nella capitale e accanto:
  Finlandia e Norvegia escluse dagli attacchi di Hard, truppe della regione nord (meno 1 di guardia per territorio) verso i territori accanto alla capitale. Righe `rientro_nord`: RIENTRO_NIENTE / ESCLUSO / FERMO / SPOSTATE / ERRORE. PC, semi 5560/5565/5570, 10 round: Finlandia mai presa, circa 20 unita' verso sud tra R3 e R4;
  Mosca tiene / cade R6 / tiene (senza leva: cade R8 / tiene / cade R7). Nella 5565 l'esercito si ferma ad Archangel con vittoria nemica 100%. Controllo della logica, non misura.
- BOMBARDIERI PRESTO (26/12, Matteo), leva `bombardieri_presto`, spenta, in nessuna casella, vale solo con bombardamento_germania (`BombardieriPresto`, `bombardieri-presto.json`): bombardieri posseduti USA 2/3/4 a R2/R3/R4, UK 2 da R3 (1 a turno, comprati prima della scorta, poi solo i persi), mai negli attacchi di Hard,
  prima della guerra fermi alla fabbrica, da R3 alla base vicina ai bersagli, incursioni da R4; trasporti USA al massimo 3/3/2 a R2/R3/R4. Sostituisce i bombardieri della quota di scorta_minaccia. Da Londra si raggiunge e torna solo dalla Germania Ovest.
- RINFORZA TESTE (26/12, Matteo), leva `rinforza_teste`, spenta, in nessuna casella, vale solo con tieni_testa (`RinforzaTeste`, `rinforza-teste.json`). Su 42 attese USA a bordo (R7-R9, E2): 14 trasporti esposti, 9 nessun carico in portata, 9 rinforzo parziale, 5 "non_regge", 5 testa non considerata; 32 su 70 territori "non_regge" ancora alleati il round dopo.
  Dopo tieni_testa, nel non combattimento, tutto il carico rimasto scarica sulla testa di maggior valore, con la scorta mandata prima; resta a bordo solo se la testa e' persa (ripresa > 85%, costo al nemico < 25% e < 50% contando il carico ancora in mare). Righe TIENI_TESTA_RINFORZO / TIENI_TESTA_NESSUN_RINFORZO.
  Stessa leva: gli USA ordinano truppe all'estero solo nelle fabbriche proprie a inizio turno (l'acquisto e' pianificato dopo un turno simulato: 26 ordini su 60 erano per fabbriche ancora nemiche, le truppe finivano in patria).
  ESITO rientro_nord (RN, 30 partite, commit 55f3337, run 51992866036, semi 5559-5588, contro E2): resta spenta. Vittorie 10 / 30% (differenza 20 punti, errore 20: al limite, non provata), Mosca caduta entro R8 20 / 20%, entro R10 37 / 30%, a fine partita 90 / 70%, russi a R8 32,3 / 40,4 (non provato).
  La Finlandia non si prende piu' ma l'esercito finisce soprattutto ad Archangel (38 mosse, 12 unita' di media) e in 27 casi su 38 la stima dava la vittoria nemica ad almeno il 50%: la regola "accanto alla capitale" non chiede che il posto regga. Leningrado non e' mai alleata a R8 (E2 27%).
  CORREZIONE rientro_nord (26/12 sera): ci si sposta solo dove il nemico vince meno di `sicurezza_pct`; tolta l'eccezione "altrove se anche restando fermi si perde"; il resto delle truppe resta a Hard. Da riprovare.
- BOMBARDIERI PRESTO, controllo su PC (3 partite, semi 5560/5565/5570, R4-R10): danno 72 PU a partita contro 31 senza (stessi semi), bombardieri persi 3,3 / 1,3. Gli USA nel loro turno del R3 sono neutrali: base in Scozia al R4, prime incursioni al R5; al R4 solo gli inglesi.
  Corretto: il tetto dei trasporti finiva al R4 e al R5 gli USA compravano 7-8 trasporti e nessuna truppa; ora l'ultimo tetto vale anche dopo (R5: 2 trasporti e circa 10 truppe).
  ESITO bombardieri_presto (BP, 30 partite, commit a97e285, run 52003620909, semi 5559-5588, contro E2): vittorie 27 / 30%, Mosca caduta entro R10 37 / 30% (non provato), ma USA+UK a ovest a R6 14,0 / 23,3 e a R8 15,4 / 29,8, primo sbarco USA entro R6 63 / 93%, trasporti USA a R8 14,5 / 18,5 (tutti oltre l'errore).
  Tedeschi a est a R7 34,3 / 43,7 (al limite). Come scritta costa piu' allo sbarco di quanto toglie alla Germania: resta spenta.
- RINFORZA TESTE, controllo su PC (3 partite, semi 5560/5565/5570): gli inglesi scaricano 10-12 unita' al R6 e 5-10 al R7 sulla testa di ponte; gli USA poco, quasi sempre perche' non hanno altro carico in portata. Nella 5560 al R10 restano 10 unita' USA a bordo per zone esposte.
  ESITO rinforza_teste (RT, 30 partite, commit 4569474, semi 5559-5588, contro E2): vittorie 53 / 30% (differenza 23 punti, errore 25: non ancora provata), Mosca caduta entro R10 27 / 30%, a fine partita 47 / 70%, Berlino presa 53 / 33%, Parigi 77 / 57%, russi a R8 47 / 40, tedeschi a ovest a R8 33 / 40; truppe a ovest uguali. Da confermare su semi nuovi.
  RB (RT + bombardieri_presto): vittorie 27%, sotto RT (-27 punti, errore 25), USA+UK a ovest a R6 13,2 contro 24,8: i bombardieri annullano il guadagno. bombardieri_presto resta spenta.
  PC, 3 partite ciascuna (semi 5560/5565/5570, R10): Egitto leggero Cairo alleato fino a R1 / R6 / R10, Mosca cade R10 / no / no; rientro_nord corretto Mosca no / R6 / no.
  ESITO 120 partite (commit 9e476c3, run 52066115585, semi 5559-5588): vittorie E2 30 / EL 33 / RP 40%, con rinforza_teste RT 53 / TE 40 / TR 27% (EL, TE = egitto_uk+egitto_leggero; RP, TR = rientro_nord corretto).
  Sommando le prove con la stessa leva, rinforza_teste vince 36 su 90 contro 31 su 90 senza: il vantaggio di RT da solo era in parte fortuna. Conferma in corso su semi nuovi 5639-5688 (E3 / R3).
  Egitto leggero: Il Cairo perso entro R8 33 / 90% (con rinforza_teste 43 / 100%), nessun calo provato a R6-R8, a ovest a R10 15,7 / 29,2 in EL (oltre l'errore), 26,4 / 31,6 in TE (no). rientro_nord corretto: russi a R8 circa 10 in meno in entrambe le prove (oltre l'errore): spenta, abbandonata.
- BOMBARDIERI PRESTO, seconda versione (27/12, Matteo): acquisti solo da R6 (USA 2 a R6, 3 da R7; UK 2 da R7), nessun tetto ai trasporti, incursioni da R4-R5 coi bombardieri di partenza. Prima versione, R4-R9: danno 64 / 23 PU, ma 36 PU in bombardieri e 10 trasporti USA contro 19 al R5. PC, 3 partite: trasporti USA 17-21 al R5. Campo `fermi` in FORTI_BOMB_BASE: dove e perche' un bombardiere non si muove.
  CONFERMA (100 partite, commit 3514c63, run 52078752558, semi 5639-5688): rinforza_teste NON confermata: vittorie E3 36 / R3 32%, Mosca entro R10 22 / 32%, Berlino 36 / 32%. A ovest R7 26,9 / 35,3 (oltre l'errore), R8 23,3 / 29,3 e R10 25,6 / 27,5 (entro). In tutto, con la leva 52 vittorie su 140, senza 49 su 140.
  BOMBARDIERI FERMI (27/12): con bombardieri_presto acceso AvanzataMassa non prende piu' i bombardieri e, se dopo l'incursione la base e' troppo lontana, atterrano nella prima base sicura raggiungibile (BombardamentoGermania.atterra). PC, 3 partite: 20 turni di incursione su 29 con un bombardiere in portata, gli altri 9 con troppi intercettori; danno R4-R10 38, 45, 38 PU.
  ESITO 110 partite (commit 36ac959, run 52090551309): bombardieri seconda versione B2 37 / E2 30%, con rinforza_teste vecchia BT 30 / RT 53%; insieme 20 su 60 con e 25 su 60 senza, nessun effetto provato; danno entro R10 41 contro 27 PU. Egitto leggero con rinforza_teste (T3, semi 5639-5688) 40 / R3 32 / E3 36%, Il Cairo perso entro R8 26 / 100%; in tutto 42 vittorie su 110 con e 41 su 110 senza. T3 con USA e UK a ovest entro R5: 14 vittorie su 25, senza 6 su 25.
- RINFORZA TESTE CORRETTA (27/12, Matteo). Nelle 80 partite con la leva 704 rinforzi: 57% dove la spiaggia regge (ripresa <=50%) o costa al nemico >=75% (persi il 21% il round dopo), 43% altrove (persi il 59%). Ora scarica solo nel primo caso, prima dove si regge meglio (`RinforzaTeste.ordine`), e tieni_testa con la leva accesa non alimenta sotto il 75%; la forza USA rimasta a bordo si raduna a un turno da una testa che regge (`RinforzaTeste.raduno`, dato `raduno_vicino`, riga RADUNO campo testa_a_un_turno).
  ESITO T4 (rinforza_teste corretta + bombardieri_presto + egitto_uk + egitto_leggero, 50 partite, commit cffc026, semi 5639-5688): 46 / E3 36 / T3 40%, non ancora provato. Verifica: 0 rinforzi a teste che non reggono e costano meno del 75% (T3 139 casi), raduno USA a un turno da una testa 429 su 711, bombardieri comprati solo da R6-R7. A ovest R7 23 contro 27 (E3) e 32 (T3), poi pari. T5 (30 partite, semi 5559-5588, commit e0e8fa4): 37 contro E2 33%; insieme 34 su 80 contro 28 su 80, non provato. Meno truppe a ovest (R6 inglesi 9,7 contro 12,8) e un trasporto in meno: e' l'Egitto leggero (stesso calo in EL da solo), che tiene 10 inglesi nel Mediterraneo contro 3; Il Cairo cade entro R8 in 25 partite su 80 contro 76.
- TRASPORTI AL SICURO (27/12, Matteo), leva `trasporti_al_sicuro`, spenta, in nessuna casella, vale con lo sbarco inglese. Su 280 partite, trasporti UK a R4 <=4: 15% di vittorie, >=5: 45%. Difetto: a R2 senza porto di casa che regge i trasporti dovevano nascere in Quebec, ma la difesa urgente ne riempiva la fabbrica (3 posti) e ripiegavano davanti a casa. Con la leva: `ProTuning.buysDefenders` tiene libera la fabbrica, i trasporti nascono solo li (`Mandatory.ONLY`), il resto in truppe; poi `CoperturaUk.viaggio` (riga TRASPORTI_VIAGGIO) li carica con le truppe vicine e li fa partire subito, sosta meno rischiosa a un turno da casa. Senza il viaggio restavano a 121 Sea Zone e un sottomarino li affondava a R4 (2 partite PC su 2). Il motore rifiuta un trasporto che lascia il carico: `SbarcoConcentrato.muovi` ora lo porta con se' (solo a leva accesa). Se fermi sono al sicuro e nessuna sosta lo e', aspettano carichi; le truppe in America vanno a piedi al porto lontano. PC, 3 partite: leva scattata in una (5560), 3 trasporti con 6 truppe salvi a R3 e R4, ma ancora in attesa davanti al Quebec. PROVA U4 NON VALIDA (50 partite, commit cffc026, run 52112071933: 20% contro E3 36%): PonteAlleato.alPorto mandava in Quebec tutte le truppe UK in America, in ogni partita, invece che sulle navi USA (caricate a R4 0 contro 7,9). Corretto: vanno al porto lontano solo quelle che riempiono i trasporti nati li' (`SbarcoUk.postiLontani`). Prova da rifare.
  Seconda correzione (27/12 sera, da rilettura turno per turno di 15 partite sul PC): (1) viaggio: le navi nemiche attorno a casa non impediscono carico e prima meta' del viaggio; (2) sosta: mai verso una zona piu' rischiosa di dove sono, se serve la zona sicura piu' vicina anche lontano da casa; (3) caricaLontani: caricano prima che raduna le porti a casa; (4) salvi: senza una zona sicura in portata le truppe restano a terra. Rifatta come U5 (semi 5639-5688, commit e0e8fa4): 34 contro E3 36%. Verifica: scatta in 29 partite, trasporti UK R4 6,6 contro 5,1 dove scatta, nessuna mossa verso rischio maggiore, dove non scatta come E3; ma in 8 su 29 i tre trasporti del Quebec affondano al R4 per un solo sommergibile (1 vittoria su 8 contro 7 su 21). Correzione (27/12 notte): `scortaLontana`, un cacciatorpediniere in Quebec prima dei trasporti se da 1 a copertura.lontano.nemici_massimi navi da guerra nemiche sono entro passi_minaccia; viaggia con loro e il rischio si calcola sul gruppo. Riga QUOTA_OVEST_ACQUISTI: scorta_lontana. Prova U6, stessi semi; R4 = rinforza_teste corretta da sola.
- NOTTE DEL 27/12. ESITO U6 (trasporti_al_sicuro con la scorta in Quebec, 50 partite, commit 924affd, semi 5639-5688): vittorie 32 / E3 36%, nessun vantaggio provato. Verifica: scatta in 30 partite; partite con almeno 2 trasporti UK persi a R3-R4 5 su 30 (U5, senza scorta, 17 su 29); trasporti UK a R4 6,8 contro 5,1 col porto esposto; due mosse (5659) verso una zona al 40-43%, sotto la soglia di 50. Resta spenta.
  ESITO R4 (rinforza_teste corretta da sola, 50 partite, stessa run): 28 / E3 36 / R3 (vecchia) 32%, errore 18 punti: ne' meglio ne' peggio. Verifica: 0 rinforzi fuori regola su 99 righe di rinforzo, prime righe dal R4 (8 partite con righe vuote gia' al R1), R1-R4 uguale a E3 in media; raduno USA a un turno da una testa 385 su 651; USA e UK a ovest contro E3 R6 -4,8 (errore 6,0), R9 +9,6 (7,7), R10 +7,3 (8,7). Tutte le prove con la leva corretta (R4, T4, T5): 48 vittorie su 130 contro 28 su 80 senza.
  I semi NON appaiano le partite: due run con lo stesso seme sono gia' diverse al R1, quindi i confronti sono tra gruppi indipendenti.
- PRODUZIONE (27/12, scelta di Matteo): `rinforza_teste` corretta entra negli Alleati consigliati (`ALLEATI_CONSIGLIATI` e `SBARCO_USA_UK`: anche i profili salvati con la casella la prendono).
- SCORTA BOMBARDIERI (27/12, Matteo), leva `scorta_bombardieri`, spenta, in nessuna casella, vale con bombardamento_germania (`ScortaBombardieri`), non compra niente. Su 835 incursioni con meno scorta che intercettori, un caccia era in portata circa 3 volte su 10. Con la leva: (1) mossa non di combattimento, i caccia liberi vanno alla base sicura (soglia_base_pct) da cui il turno dopo raggiungono una fabbrica difesa e tornano, al massimo quanti gli intercettori; restano quelli della capitale, delle teste di ponte e della flotta minacciata (riga FORTI_BOMB_SCORTA, campo `fermi`); (2) in combattimento quei caccia non li prendono Hard ne' AvanzataMassa; (3) dopo l'incursione tornano sulla portaerei solo se la flotta e' minacciata. Le basi aeree danno il bonus solo all'inizio della mossa di combattimento: per questo `trattenute` si ricalcola finche' nessun aereo si e' mosso.
  PC, 3 partite (5644, 5679, 5684, R10): 3 spostamenti di caccia, 2 incursioni scortate; il limite sono i caccia posseduti (0-2 per nazione contro 4-5 intercettori), le altre incursioni restano saltate. Prova in corso: SB = produzione + leva, 50 partite, contro R4.
  ESITO SB (50 partite, commit 2ecb8c0, run 52171012304, semi 5639-5688): 42 contro R4 28 e E3 36%, errore 19: non provato. Verifica: caccia spostati in 38 partite (95 volte); incursioni contro intercettori con scorta 44 su 81 (R4 34 su 80), bombardieri persi in queste 17 su 98 (R4 24 su 106), saltate 101 (R4 106).
  DIFETTO trovato: in circa 40 saltate su 100 l'altra fabbrica non aveva caccia e nessuno la bombardava: la ripartizione guardava solo la capacita'. Con la leva ora i bombardieri scelgono prima i bersagli coperti dalla scorta (o senza caccia), poi quelli dove bombardieri e caccia insieme bastano, poi gli altri (`ScortaBombardieri.ordine`). Prova in corso: SC, 50 partite, contro R4 e SB.
  ESITO SC (scorta con scelta della fabbrica, 50 partite, commit a3ad462, run 52192156208, semi 5639-5688): 46 contro R4 28 e E3 36%, errore 19: non provato. Verifica: saltate 33 (R4 106, SB 101); 12 con l'altra fabbrica libera ma non usata (bombardieri che non la raggiungono: dedotto dal codice, non letto nei salvataggi); con caccia nemici scortate 32 su 58 (R4 34 su 80); danno 1565 PU (R4 1224), persi 61 bombardieri su 337 voli (R4 58 su 284); caccia spostati 69 volte in 29 partite; in 4 righe su 68 caccia in posizione ma incursione senza scorta; R1-R4 come R4. Mosca caduta entro R10 12 su 50. PRODUZIONE dal 28/12 (scelta di Matteo): `scorta_bombardieri` in `ALLEATI_CONSIGLIATI` e `SBARCO_USA_UK`.
  TRASPORTI AL SICURO, rilettura U6 contro E3 (28/12): trasporti UK R4 6,7 / 5,8, inglesi a ovest R5 7,5 / 6,0, poi pari (R6 12,8 / 12,8; trasporti R7 8,1 / 7,9; R8 12,5 / 15,1, dentro l'errore): salva circa un trasporto, che entro il R7 non si vede piu'. Prova in corso: U7 = nuova produzione + trasporti_al_sicuro, 50 partite, contro SC.
  ESITO U7 (nuova produzione + trasporti_al_sicuro, 50 partite, commit 34b9b6d, semi 5639-5688): 30 contro SC 46% (errore 19: non provato); con U6 31 su 100 contro 41 su 100 senza (E3, SC; errore 13). Scatta in 32 partite, 6 vinte. Trasporti UK R4 6,9 / 5,9, ma inglesi a ovest R6 12,9 / 14,4 e R7 14,9 / 18,4: le navi si salvano ma restano lontano (convoglio fermo in Canada a R3 e R4 in piu' partite) e qualche mossa va da una zona sicura a una al 37-46% (5660, 5679). Resta spenta.
- PROVA AMPIA (28/12, Matteo): OG = Alleati consigliati di oggi, PR = senza le tredici leve dal 23/12 (`--stratega-spento` ora vale anche per Pro+ (Europe 1940), toglie leve alle caselle), 300 + 300 partite, semi 5700-5999, tre blocchi. Le correzioni di codice senza leva restano in tutte e due. Controllo sul PC (5690): PR non registra nessun codice delle leve nuove.
  TRASPORTI AL SICURO, perche' non rende (U6 + U7, 62 partite in cui scatta): in 30 il convoglio carico e' ancora oltremare al R4 (5 vinte; inglesi a ovest R5 5,1, R6 9,2, R7 11,0), nelle altre 32 no (8 vinte; 7,9 / 14,8 / 15,6); senza regola (E3 + SC, 100 partite) 41 vinte, 6,6 / 13,6 / 17,0. Legame, non causa: nelle 30 il mare e' piu' pericoloso. Soste: 46 righe su 125 ferme, 9 mosse verso un rischio maggiore, sotto la soglia con scorta. Idea proposta a Matteo: il convoglio dal Canada viaggia con la flotta USA.
- PROVA AMPIA, ESITO (run 52244194629, verificata in cloud il 28/12): vittorie alleate OG 93 / PR 60 su 300 (31 / 20%, errore 7 punti). Il riferimento della produzione e' 31%, non il 46% delle 50 partite SC. Mosca caduta entro R10 104 / 148; UK+USA a ovest R6 21,1 / 6,0, R8 27,5 / 6,8. Costi: Il Cairo dell'Asse al R5 70 / 46%, danno dei bombardieri 66 / 128 PU. Sbarco USA+UK insieme al R5 162 su 300 (68 solo USA, 61 di queste col porto inglese esposto al R2). Tutte le 447 sconfitte finiscono con Mosca, Leningrado, Stalingrado e Il Cairo all'Asse.
- CONVOGLIO DAL CANADA CON LA FLOTTA USA (28/12, ramo `convoglio-usa-cloud`, leva `trasporti_al_sicuro`, spenta). Prove in cloud: workflow `ProPlus Prova Cloud` (commit con `[prova-cloud]`, `proplus/ci/prova-cloud.json`), zip nella release `prova-convoglio`.
  Correzioni: (1) dal round prima dello sbarco `CoperturaUk.viaggio` sceglie, tra le zone sicure, quella da cui si raggiungono piu' spiagge in comune con la flotta alleata (`spiaggeComuni`, `pronta`); la Normandia e' a un turno solo da 103, 104, 108, 109, 110, 118, 119. (2) `SbarcoConcentrato.muovi` porta il carico solo per i trasporti del convoglio nato oltremare (`CoperturaUk.delConvoglio`): prima valeva per ogni mossa inglese, anche col porto che regge.
  ESITO CW (120 partite, commit 541399e, semi 6051-6170, contro OG): UK+USA a ovest R5 15,8 / 14,8, R6 26,7 / 21,1, R7 32,6 / 27,7 (R6-R7 oltre il caso), R8 30,7 / 27,5, R9-R10 pari. Porto esposto (73 / 189): R6 25,5 / 18,1, R7 32,1 / 25,2, inglesi a terra al R5 67 / 43%, trasporti UK persi al R3 0,3 / 1,8. Porto che regge (46 / 104): nessuna differenza oltre il caso. Vittorie 49 su 120 / 93 su 300 (p 0,06). Convoglio carico in 39 partite esposte su 73.
  Gli USA hanno 2,5 trasporti in meno al R5 nelle partite esposte: le truppe inglesi del Canada usano navi proprie e il ponte sui trasporti USA (`PonteAlleato`) non serve piu'. Atteso.
  28/12 sera, Matteo: IN PRODUZIONE. `trasporti_al_sicuro` in `Stratega.ALLEATI_CONSIGLIATI` e `SBARCO_USA_UK` (anche i profili salvati con la casella Alleati). Da qui `Allies=si` la comprende: una base senza vuole l'elenco esplicito o `--stratega-spento`. Riferimento della nuova produzione: CW, 41% su 120 partite (il 31% e' senza la leva).
  Aperto: in alcune partite il convoglio non trova una rotta sicura (6097).

### Step VERIFICA LEVE e AVANZATA PRUDENTE (2026-12-29)
- Run TL (52376147553, 400 partite, semi 6200-6599, caselle esatte): Alleati 157 su 400 = 39%. Riferimento della produzione. Archivio: libreria del progetto, `risultati/verifica-leve-29dic.md`. Ogni partita scrive `mosse.jsonl.gz` (`RegistroMosse`).
- Difetto di `avanzata_massa`: 1003 avanzate su 2723 partivano con ripresa stimata >= 90% e costo per l'Asse < 75% (USA: 34% ripresi entro un round, 5% dove la presa regge); gli inglesi contati seguivano solo nel 52%, perche' `sbarco_comune` prenotava le stesse truppe per uno sbarco USA dello stesso round.
- Interruttore `avanzata_prudente` (SPENTO, in nessuna casella; agisce solo con `avanzata_massa`): (1) `AvanzataMassa.troppoCerta`: niente avanzata con ripresa >= `ripresa_quasi_certa` (90) e costo < `costo_minimo_ripresa_certa_pct` (75), esito `ripresa_certa`; (2) si contano solo gli inglesi che partono da un posto di valore minore del bersaglio preso (`valoreDopo`); (3) il minimo di inglesi che serve e' prenotato (proprieta' `Pro+ avanzata prenotate: <alleanza>`, vale un round): `ReteSbarchi.rinforzi` non li conta per altri posti, `PonteConcentrato.piano` non li carica altrove se il posto e' stato preso, `AvanzataMassa.attese` li tiene per primi. Autoplay: `--profilo-caselle Allies=si,Axis=si --stratega-acceso Allies=avanzata_prudente`.
- Prova AP: 200 partite, semi 6610-6809, ramo `avanzata-prudente`, contro TL. Accensione: decide Matteo.

### Step GUARNIGIONI FERME (2026-12-29, ramo `guarnigioni-ferme` da `verifica-leve`)
- Difetto (in produzione): `ProTuning.heldUnits` e `combatHeldUnits` tolgono le unita' dalle mosse di Hard, ma i trasporti scelgono il carico dal territorio (`ProTransportUtils.getUnitsToTransport...`) ed escludono solo le unita' gia' mosse: le guarnigioni di `tieni_testa` partivano via mare. TL, R5-R12: 1,15 unita' a partita nel non combattimento, 1,1 nel combattimento. Riprodotto in `GuarnigioniFermeTest`.
- Interruttore `guarnigioni_ferme` (SPENTO, in nessuna casella): `ProTuning.unloadableHeldUnits` (default vuoto, Hard identica; due agganci in `ProNonCombatMoveAi`) e `ProPlusTuning.amphibiousHeldUnits` = `combatHeldUnits`. Autoplay: `--profilo-caselle Allies=si,Axis=si --stratega-acceso Allies=guarnigioni_ferme`.
- Prova GF: 200 partite, semi 6820-7019, contro TL. Accensione: decide Matteo. Esito: guarnigioni partite via mare 2,3 -> 0,01 a partita, USA+UK a ovest +2 unita' R5-R12, vittorie 157/400 -> 91/200, MA effetto collaterale: fermava anche le truppe che `spola` e `sbarco_concentrato` tengono in attesa in Egitto, Sudafrica e Quebec, e Il Cairo restava all'Asse piu' spesso (R6 61 -> 74%).
- Correzione (29/12): la regola vale solo per le unita' del piano di `tieni_testa` (`p6a.rete.tenuta`). Nuova prova GG, semi 7224-7423.
- Prova AP (`avanzata_prudente`, ramo omonimo, PR 4, 200 partite, semi 6610-6809): avanzate a ripresa quasi certa 1003 -> 0, unita' perse dopo le avanzate 31 -> 8 a partita, truppe a ovest uguali, vittorie 39 -> 36,5%, Parigi libera entro R12 55 -> 41%. Resta spenta.
- Prova GP (29/12, Matteo): `guarnigioni_ferme` e `avanzata_prudente` insieme, ramo `guarnigioni-e-prudente`, 200 partite, semi 7024-7223, contro TL.
- ESITO GG (`guarnigioni_ferme` corretta, 200 partite, semi 7224-7423, contro TL): guarnigioni via mare 1,15 (+1,1 nel combattimento) a partita -> 0; USA+UK a ovest R5-R12 31,8 / 28,2 (gia' +1,7 al R5); Africa -1,1 / -1,7; vittorie 40 / 39%.
- ESITO GP (due regole insieme, 200 partite, semi 7024-7223, contro TL): guarnigioni via mare 0, avanzate a ripresa quasi certa 0, inglesi prenotati arrivati 81%; ovest 32,7 / 28,2; Parigi libera entro R12 40 / 55%; vittorie 40 / 39%.
- 29/12, Matteo: IN PRODUZIONE tutte e due. `guarnigioni_ferme` e `avanzata_prudente` in `Stratega.ALLEATI_CONSIGLIATI` e `SBARCO_USA_UK` (anche i profili salvati con la casella). Da qui `Allies=si` le comprende: una base senza vuole `--stratega-spento Allies=guarnigioni_ferme+avanzata_prudente`. Riferimento della nuova produzione: GP, 80 su 200 = 40%.

### Step PARTENZA DIFESA (2026-12-29, ramo `partenza-difesa` da `guarnigioni-e-prudente`)
- Difetto: su 400 partite TL, 1861 partenze di una nazione con almeno 10 unita' da un territorio a ovest, 80% decise da `avanzata_massa`; l'Asse riprende subito il posto lasciato nel 36% dei casi (4% quando la nazione resta).
- Interruttore `partenza_difesa` (SPENTO, in nessuna casella; agisce solo con `avanzata_massa`, USA e UK), classe `PartenzaDifesa`: un territorio che oggi regge (ripresa <= `soglia_tenuta`) e dopo la partenza no tiene la guardia minima con cui regge, alleati che restano compresi; senza quella guardia l'attacco parte lo stesso solo se il bersaglio vale `fattore_scambio` (2, in `avanzata-massa.json`) volte i territori scoperti (`PartenzaDifesa.valore`: produzione, doppia con fabbrica, citta' e capitale, senza obiettivi nazionali: con quelli la forza andava avanti e indietro tra Normandia e Francia del Sud, partita 7434), altrimenti esito `scopre` e si prova il successivo. Chi segue lascia la stessa guardia, salvo quanto serve alla forza avanzata. Registro: campo `partenze` nelle righe `avanzata_massa` (esiti `non_reggeva`, `difesa`, `guardia`, `scambio`, `scopre`, `serve_avanti`).
- Qui il costo per il nemico non vale come tenuta: due fanterie costano sempre piu' del 50% di quanto valgono e il posto si perde lo stesso.
- Le guardie decise non le muove piu' nessuno in quel turno (`ReteSbarchi.Stato.guardie`: ne' Hard, ne' i trasporti, ne' `SbarcoConcentrato`): prima Hard ne spostava 12 su 12 (partita 7434 R8).
- Prova PD: `--stratega-acceso Allies=partenza_difesa` sopra la nuova produzione, 200 partite, semi 7436-7635, contro GP (stessa produzione senza la regola).

### Step SCORTA SCARICO (2026-12-29, ramo `scorta-scarico` da `partenza-difesa`)
- Difetto: su 200 partite GP, 1652 trasporti inglesi su 9830 persi nel round dopo lo scarico; 1418 (86%) in zone con meno di 9 PU di scorta e, di questi, 905 con navi inglesi libere in portata. Hard giudica la zona di scarico non tenibile e manda le navi altrove; bastano 1 o 2 aerei per affondare tutto. USA meno dell'1%.
- Interruttore `scorta_scarico` (SPENTO, in nessuna casella; solo Regno Unito), classe `ScortaScarico`, dati `scorta-scarico.json`: (1) prima del non combattimento di Hard le navi da guerra di superficie libere (no portaerei, no sommergibili) che arrivano a una zona di scarico possibile sono trattenute; (2) dopo Hard, `copri` le manda dove la perdita attesa (media, per il nemico peggiore, del guadagno TUV con tutta, meta' e un quarto della sua forza in portata; scorta compresa) cala di almeno 3 PU; (3) le navi che non servono tornano a Hard con un secondo passaggio di `super.move(true, ...)` in cui tutto il resto e' trattenuto.
- Registro tipo `scorta_scarico` (`SCORTA_SCARICO`, `SCORTA_SCARICO_NESSUNA`): per zona trasporti, minaccia, perdita attesa prima e dopo, navi.
- Prova SS: `--stratega-acceso Allies=scorta_scarico`, 200 partite, semi 7700-7899, contro GP.
- ESITO PD (200 partite): guardie rimaste 280 su 307 (le altre 27 caricate dai trasporti di `RinforzaTeste`, corretto: `RinforzaTeste.tenuta` e `TieniTesta` escludono le guardie), partenze quasi totali 3,44 -> 2,08 a partita, riprese subito 0,86 -> 0,52, USA a ovest R12 20 -> 28, attacchi in massa USA entro R12 1,56 -> 0,71, vittorie 85 su 200 (GP 80, nel caso).
- ESITO SS (200 partite): 1135 scatti, navi arrivate 1135 volte; trasporti inglesi persi R5-R12 39,8 -> 31,1 PU a partita (z -3,0), navi in piu' perse 2,2 PU, sbarcati a ovest R5-R8 27 -> 30; dal R13 nessun guadagno; vittorie 92 su 200 (nel caso). 147 scatti portano la nave in una zona senza minaccia: e' la nave che si toglie da un posto dove sarebbe persa.
- 29/12, Matteo ("se vanno bene le mettiamo in prod entrambi"): IN PRODUZIONE tutte e due, in `Stratega.ALLEATI_CONSIGLIATI` e `SBARCO_USA_UK`. Una base senza vuole `--stratega-spento Allies=partenza_difesa+scorta_scarico`. Prova DR: produzione con le due regole insieme, 200 partite, semi 7900-8099, contro GP: sara' il nuovo riferimento.
- ESITO DR (produzione attuale, 200 partite, semi 7900-8099): NUOVO RIFERIMENTO, 90 su 200 = 45%. Guardie 142 su 144, scorte 1124 su 1124, trasporti inglesi persi R5-R12 39,8 -> 29,9 PU. Effetto collaterale di `partenza_difesa`: quando l'avanzata rinuncia, Hard stacca pezzi (prese USA a ovest con al massimo 6 unita' di terra 1,0 -> 2,15 a partita, R5-R12, 83% riprese subito).

### Step ATTACCHI CONCENTRATI (2026-12-30, ramo `attacchi-piccoli` da `proplus`)
- Interruttore `attacchi_concentrati` (SPENTO, in nessuna casella; USA e Regno Unito), classe `AttacchiConcentrati`, dati `attacchi-concentrati.json`, aggancio nuovo `ProTuning.dropsWeakAttack` (default vuoto, Hard identica) nell'ultimo controllo di `ProCombatMoveAi`: le unita' liberate possono andare su altri attacchi.
- Ferma (A) i logoramenti (`isStrafing`) che le proprie unita' vincono meno del 75% delle volte: Hard conta sull'alleato, che segue 18 volte su 397 (DR: 0,55 a partita USA, -15 PU); (B) i distacchi via terra di al massimo 6 unita' di terra, da un posto con almeno 8 da cui parte meno della meta', verso un territorio non capitale che l'Asse riprende almeno il 50% delle volte.
- Registro tipo `attacchi_concentrati` (`LOGORAMENTO_FERMATO`, `DISTACCO_FERMATO`). Diario: motivi `logoramento_senza_speranza`, `distacco_piccolo`.
- Prova AC: `--stratega-acceso Allies=attacchi_concentrati`, 200 partite, semi 8110-8309, contro DR. Accensione: decide Matteo.
- ESITO AC (200 partite, contro DR): regola come scritta (3053 attacchi fermati, 1 partito lo stesso con altre unita'), logoramenti USA 0,55 -> 0 a partita, prese piccole USA 2,15 -> 0,81 e UK 2,37 -> 1,29 (R5-R12), a ovest R12 USA 25,6 -> 31,8 e UK 22,1 -> 27,8, Asse a ovest +5, terra italiana +8, forza ferma >= 5 round 88 -> 110 partite, vittorie 100 (DR 90, nel caso). DIFETTO della regola: fermava anche le riprese del Cairo (11 casi, 3 nell'ultimo round di partite vinte dall'Asse: 8159, 8220, 8247).
- Correzione: `cittaChiave` esclude anche le citta' della vittoria. Prova AD: 200 partite, semi 8310-8509, contro DR.
- ESITO AD (regola corretta, 200 partite, semi 8310-8509, contro DR): VALIDA. 2865 attacchi fermati in 186 partite entro R12, 1 partito lo stesso, 0 verso capitali o citta' della vittoria (i distacchi), 1 scatto prima del R6. Prese piccole R5-R12 USA 2,15 -> 0,71, UK 2,37 -> 1,50; logoramenti USA persi 0,55 -> 0 a partita. AC+AD (400) contro DR a R12: USA a ovest 25,6 -> 30,7, UK 22,1 -> 26,5, Germania a ovest 57,6 -> 61,6, terra italiana 38,6 -> 45,3. Vittorie 104 (AC 100, DR 90 su 200: nel caso). Mosca all'Asse entro R15 50 -> 40%. Partite con 30+ unita' alleate distrutte in un round a ovest 75 -> 95 / 88 su 200. Il blocco in Normandia resta (forza ferma >= 5 round: DR 88, AC 110, AD 87).
- PRODUZIONE dal 30/12 (scelta di Matteo): `attacchi_concentrati` in `ALLEATI_CONSIGLIATI` e `SBARCO_USA_UK` (35 leve). Nuovo riferimento = AD (104/200, semi 8310-8509).

## Step SCAMBIO BASSO (30/12)
- Tenuta 65/80% proposta e NON provata: su DR+AD nessun bersaglio scartato da AvanzataMassa ha ripresa tra 50 e 90% (dove e' in bilico passa gia' la clausola di costo). Negli sbarchi (`RETE_RINVIO`) solo 32-42 partite su 200.
- Blocco in Normandia: viene da `partenza_difesa`. Forza ferma >= 5 round su 200 partite: senza GP 34, SS 38; con PD 88, DR 88, AC 110, AD 87. Esito `scopre` da Normandia a Francia del Sud (valore 1,5 volte) 275 volte in DR, 336 in AD, con ripresa del posto nuovo quasi sempre <= 50%.
- Leva `scambio_basso`, spenta, in nessuna casella, vale con `avanzata_massa` + `partenza_difesa`: `fattore_scambio_basso` 1,5 al posto di 2, solo se il posto nuovo regge (ripresa <= `soglia_tenuta`; `Config.perRipresa`). Prima versione senza questa condizione: nel seme 8510 R7 lasciava la Normandia (ripresa 0%) per la Francia del Sud (85%). Olanda (0,75) resta fuori.
- Prova SB2: 200 partite, semi 8514-8713, contro AD (produzione). Locali 8510-8513.
- Partite locali della regola corretta: 8510 (R9) e 8513 (R8) scattano, mossa fatta; 8714, 8715 non scattano.
- ESITO SB2 (200 partite, semi 8514-8713, contro AD): regola come scritta (134 scatti in 101 partite, tutti presi, 132 Normandia -> Francia del Sud, stima di ripresa sempre <= 50%, R1-R5 identici), blocchi >= 5 round 87 -> 58, ma PEGGIORA: vittorie 104 -> 84; dove il caso si presenta 63/102 (AD) contro 48/101, altrove 41/98 contro 36/99. Dopo 6 round dal caso a ovest USA 40,9 -> 28,0, UK 31,1 -> 15,4. Francia del Sud persa entro 2 round 76/132, Normandia 89/132. `scambio_basso` resta spenta: il blocco in Normandia non era il problema.
- DIFETTO della stima: `AvanzataMassa.inPortata` usa `getMax`, cioe' il nemico singolo piu' forte. In Francia del Sud l'Italia attacca per prima e logora, la Germania finisce: 37 perdite su 76 vengono da due nazioni in successione. Stessa stima in tieni_testa, partenza_difesa e attacchi_concentrati (da verificare una per una).
- Step STIMA DUE NEMICI (30/12, scelta di Matteo "Correggi e prova"): interruttore `StrategaInterruttori.STIMA_DUE_NEMICI` (`stima_due_nemici`, spento, in nessuna casella, solo USA e UK). `AvanzataMassa.inPortata` riempie `Portata.ondate` (una per nazione nemica, in ordine di turno, da `ProOtherMoveOptions.getAll`, ora public) e `risposta` -> `inSuccessione` le fa attaccare una dopo l'altra contro cio' che resta: ripresa = 1 - prodotto delle tenute, costo sommato. Con un solo nemico in portata il conto e' quello di prima. Vale per attacco, seguito e guardie di `PartenzaDifesa`, NON per `TieniTesta`, sbarchi e Russia. Nel registro `ripresa_un_nemico`, `ripresa_prima_un_nemico`, `ripresa_dopo_un_nemico` = stima vecchia. Test `StimaDueNemiciTest`. Misura su AD: solo 7 avanzate su 672 con stima <= 50% cadono per Italia e poi Germania (SB2: 29 su 689).
- Prova DN: `stima_due_nemici` da sola sulla produzione, 200 partite, semi 8740-8939, contro AD. Locali 8720-8721 (DN), 8724-8725 (con scambio_basso); prossimo seme libero 8940.
- Prova DN NON VALIDA (vittorie 68/200 contro 104): il costo sommato delle due nazioni faceva passare 503 avanzate con ripresa certa. Corretto: la stima a due nemici non e' mai piu' permissiva di quella a uno (ripresa = massimo, costo = minimo) e un posto di partenza che cade contro due nemici e' giudicato come con uno (`Portata.unNemico`, riga `ripresa_prima_due_nemici`), non lasciato aperto.
- Prova DB: `stima_due_nemici+scambio_basso` con la stima corretta, 200 partite, semi 8944-9143, contro AD.
- Prova DN2: `stima_due_nemici` con la stima corretta, 200 partite, semi 9144-9343, contro AD.
- ESITO DB (`stima_due_nemici` + `scambio_basso`, 200 partite): 93 scatti, 0 avanzate di troppo, Francia del Sud persa entro 2 round 35/90 (SB2 76/132), vittorie 100/200 (AD 104, SB2 84), Parigi entro R12 40% -> 26%. `scambio_basso` resta spenta.
- ESITO DN2 (`stima_due_nemici` da sola, 200 partite): 31 avanzate fermate (6 volte Hard attacca lo stesso il posto con meno unita'), 54 guardie piu' grandi e 0 posti persi, cadute per Italia poi Germania 7 -> 0, vittorie 89/200 (nel caso). Funziona ma non da' vantaggi misurabili: spenta, salvo diversa scelta di Matteo.
- STUDIO MOSCA (31/12, sola lettura, 800 partite + altre 800 di ricontrollo; `mosca*.py`, risultati/mosca-31dic.md): la Russia a fine R3 ha spesso l'esercito a Bryansk (accanto a Mosca) e al R4 la svuota verso l'Ucraina; al R5 circa 30 carri e meccanizzati tedeschi ci entrano e al R6 prendono Mosca. Con almeno 8 russi a Bryansk a fine R4 Mosca cade R6-R7 3% contro 19%, entro R12 11% contro 37% (ricontrollo 2/19 e 12/38); a parita' di forza tedesca 11/26 e 10/28. Legame, non causa: con Bryansk piena a R3 e tenuta solo 41 partite su 551 (0 cadute R6-R7). Leva proposta, NON scritta: tenere Bryansk al R4. Gia' bocciate: rientro_nord, capitale_oltranza, chiudi_strada.
