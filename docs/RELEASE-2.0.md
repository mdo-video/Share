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
