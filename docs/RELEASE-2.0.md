# MDO Share 2.0 — nuovo trasferimento locale

- Android e Windows: selezione multipla, una richiesta per batch, lista di tutti i file e dimensione totale, accetta/rifiuta, avanzamento cumulativo, annullamento, cronologia persistente e apertura ricevuti.
- Nuova scoperta tramite broadcast globale e delle sottoreti reali, nomi modificabili e IP visibili; collegamento IPv4 manuale se la scoperta non funziona.
- TLS 1.2/1.3, verifica fingerprint del certificato annunciato, codice destinatario da confrontare sui due dispositivi. SHA-256 di ciascun file prima della conferma, salvataggio senza sovrascrittura e rimozione dei parziali in caso di errore.
- Android: condivisione dal menu di sistema, testo/link come file .txt, modalità ricezione in background esplicita con notifica e conferma, comandi rapidi, interfaccia MDO Fluid condivisa con Acqua, tema chiaro/scuro.
- Windows: nuova Home, lista dispositivi, selezione o trascinamento file (se il supporto nativo è disponibile), cronologia vera, apertura cartella ricevuti, stato aggiornamenti.
- Stessa identità Android e firma precedente verificata in CI; nessun token GitHub inserito nel client pubblico.

## Limiti da conoscere
Aggiornare entrambe le estremità: protocollo 2 non ripiega sul precedente TCP in chiaro. Funziona sulla rete locale Wi-Fi/Ethernet o hotspot senza access point isolation; non implementa il protocollo AirDrop di Apple, AWDL, Bluetooth o Wi-Fi Direct autonomo. Non è compatibile con AirDrop nativo iOS/macOS. Non è una modalità contatti verificati: il nome è auto-dichiarato, confrontare il codice su entrambi i dispositivi prima dell'accettazione. La ricezione Android in background richiede notifiche e servizio attivo. I file ricevuti prima di un annullamento restano salvati. Un massimo di 100 file per invio; nessuna ripresa automatica parziale. Le prove CI verificano il protocollo TLS lato Python e il build Android/Windows, non sostituiscono le prove Android↔Windows e Android↔Android su dispositivi reali.

## Installazione
APK e EXE della medesima release. Non disinstallare l'app Android precedente; aggiornamento con la stessa firma. Consentire le notifiche su Android per la modalità background. Su Windows consentire MDO Share nel firewall solo sulle reti private se richiesto. Non disattivare il firewall. File in Download/MDO Share (su Android 8/9 nell'area Download privata dell'app, accessibile dalla cronologia).

## Web Share — iPhone / browser
Da Android apri Web Share, scegli un IP Wi-Fi/hotspot e avvia la sessione. Scansiona il QR dall'iPhone o digita il link in Safari. L'iPhone può caricare file (conferma su Android per ogni file), oppure scaricare quelli esplicitamente selezionati su Android. Sessione di 30 minuti, accesso tramite link casuale temporaneo, stop manuale, download HTTP Range, massimo 20 GiB per file, massimo 1.000 file condivisi. Android deve restare aperto e connesso alla rete. Nessuna installazione su iPhone. Non è un sito ospitato online né una PWA installabile offline. HTTP locale non cifrato: usare esclusivamente reti private fidate, non condividere il link. Non è compatibile con AirDrop di sistema. La modalità nativa continua a usare TLS; l'app Windows resta compatibile con il protocollo 2.0.7. Test Android↔Safari su dispositivi reali ancora necessari.

## Connessione diretta (2.0.9)
Android può creare una rete temporanea tramite LocalOnlyHotspot (API 26+), protetta dalla password generata dal sistema, senza router né condivisione dati mobili. Concedere il permesso dispositivi Wi-Fi vicini (Android 13+) o posizione sulle versioni precedenti; su iPhone scansionare prima il QR Wi-Fi, poi il QR Safari. La rete si chiude con Termina, chiusura dell'attività o dopo 30 minuti. Su alcuni telefoni il sistema può impedire l'hotspot o non esporre l'indirizzo: modalità rete esistente/hotspot manuale resta disponibile. Il Wi-Fi Direct standard non è esposto a Safari. HTTP non cifrato sopra la rete Wi-Fi protetta. Verifica Android/iPhone fisica ancora necessaria.

## 2.0.10 — Interfaccia iPhone
Schermata dedicata, QR a passaggi, rilevamento apertura del browser tramite richiesta autorizzata dei file, lista file inline con icone e dimensioni, palette completa per dialoghi e navigazione. Non mostra la lista dispositivi Android durante l'abbinamento. Il protocollo HTTP e la modalità hotspot restano invariati. Il segnale Safari raggiunto indica un accesso precedente alla sessione, non la presenza in tempo reale. Da verificare su dispositivi reali.

## 2.0.11 — Anteprime file Android
Miniature locali per immagini, PDF e video; PDF sfogliabili all'interno di Share, foto in anteprima grande, fotogramma video e riproduzione tramite app compatibile. Anteprime in selezione, sessione iPhone e cronologia ricevuti. Decodifica fuori dal thread UI, cache miniature limitata, dimensioni bitmap limitate. File non leggibili o non supportati mantengono icona e apertura esterna. Non trasferisce miniature via rete, non apre automaticamente allegati. Anteprima Safari non ancora inclusa. Test su dispositivo necessari.

## Launcher icon — Share identity
New native launcher resource with emerald background and bidirectional arrows; adaptive and themed icon variants, round launcher reference, identical artwork in the Android Home header and generated PWA icons. PWA offline cache bumped to v4. Existing iPhone Home shortcuts may require removal and re-add to refresh the OS-cached icon. Android application ID, signing and transfer logic unchanged.

## Unified appearance
Android saves Automatico / Chiaro / Scuro in app settings. Green/sage light palette and shared Roboto typography with the PWA and local transfer portal. Native dark palette unchanged. Browser choice passes via a nonsecret query parameter; file transfer and authentication protocol unchanged. Separate devices retain independent preferences.


## Fluid — compatibilità responsive
CSS condiviso del portale locale e della PWA: normalizzazione del ridimensionamento automatico del testo, rispetto delle safe area laterali, navigazione più compatta in orizzontale e ritorno a capo nei contenitori stretti. Nessun blocco dello zoom o cambiamento del protocollo. La CI aggiunge WebKit (simulazione iPhone) e più viewport Chromium con screenshot, controlli delle palette, overflow e navigazione. WebKit in CI non equivale a Safari su iPhone fisico. Il FluidEngine vendorizzato è verificato tramite blob Git, senza dipendenza dal repository Acqua durante la compilazione. Esiti del nuovo ciclo CI da verificare.

## Condivisione via QR Code
La voce Android «Condividi con QR Code (iPhone)» identifica la sessione web, utilizzabile anche da Android nel browser. I testi di invio, ricezione e connessione non sono più vincolati a Safari. Nessuna modifica al protocollo di trasferimento.

## Operazioni cronologia Android
Pressione prolungata su trasferimento concluso o anteprima ricevuta, menu accessibile anche dai tre puntini: anteprima, apertura, condivisione Android, copia nome, dettagli e rimozione dalla cronologia con conferma. La rimozione non cancella i file, non interrompe trasferimenti attivi ed è persistente. Le operazioni sui file richiedono un URI ricevuto disponibile; nessuna modifica al protocollo.

## Download multiplo nel browser (iPhone e Android)
Con due o più file disponibili, «Scarica tutti (N) · ZIP» avvia un unico download con dimensione totale dei file visibile. Lo ZIP contiene i file originali senza ricompressione di foto/video e viene prodotto in streaming da Android, senza archivio temporaneo né Blob JavaScript. Nomi duplicati vengono distinti con suffissi; i download singoli e HTTP Range restano disponibili. Su iPhone, aprire lo ZIP nell’app File per estrarlo. La sessione locale deve restare attiva; il download ZIP non supporta la ripresa parziale (si può riprovare). Compatibilità su iPhone fisico da verificare.

## Invio rapido a iPhone
Seleziona i file dalla Home con «Invia a iPhone» o direttamente dal menu Condividi di Android scegliendo «Share · Invia a iPhone». L'app prova a individuare l'indirizzo IPv4 del Wi-Fi attivo; dopo la preparazione compare il QR da inquadrare con Fotocamera. Il link #quick mostra direttamente il download, senza schede o menu: file singolo oppure ZIP, con elenco facoltativo. Se il Wi-Fi non è disponibile, usa la rete privata diretta (QR rete + QR Share) o seleziona manualmente la rete/hotspot. Restano le opzioni tradizionali. Il limite è ora 1.000 file, senza troncamento silenzioso: una selezione oltre il limite richiede di scegliere un altro gruppo. Un token di lista a lunghezza fissa evita URL lunghi; i file dello ZIP restano gli originali. Verifica fisica su iPhone e Android necessaria; HTTP locale non cifrato, usare reti private fidate, sessione di 30 minuti.

## QR download immediato e invii consecutivi
L’invio rapido mostra di default un QR che punta direttamente all’allegato HTTP (singolo file o ZIP dell’elenco selezionato). L’iPhone può chiedere la conferma nativa del download; per vedere prima l’elenco, usare «QR con elenco». Sul mittente compaiono dati originali inviati, percentuale e velocità durante lo streaming, e il completamento soltanto dopo l’invio al browser, non una conferma di salvataggio su iOS. Con «Invia altri file» si rinnova il link privato mantenendo la rete esistente, se ancora disponibile. Il QR precedente diventa inutilizzabile. Restano il limite di 1.000 file, il download singolo, lo ZIP senza perdita e la connessione diretta in due QR. Da verificare con Fotocamera/Safari su iPhone fisico; su Wi-Fi usare esclusivamente reti private fidate.
