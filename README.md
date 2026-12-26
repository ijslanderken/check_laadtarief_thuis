# Laadprijs

Android-app die de Belgische EPEX day-ahead kwartierprijzen omrekent naar je eigen tarief en vergelijkt met het CREG-tarief voor de terugbetaling van thuisladen met een bedrijfswagen.

Jouw prijs = (A × EPEX + B + C) × D + E. De waarden A tot E stel je in de app in via Instellingen.

De app gebruikt geen externe bibliotheken.

## APK downloaden

Open **Actions** → **Build APK**, klik op de bovenste geslaagde build van `main` en download onderaan het artifact `laadprijs-apk`. Je moet aangemeld zijn bij GitHub.

## CREG-tarieven

De tarieven staan in [`src/main/assets/creg.json`](src/main/assets/creg.json), in €/kWh, per gewest en per kwartaal. De app kiest in deze volgorde:

1. je handmatige waarde in Instellingen;
2. `creg.json` van de branch `main` op GitHub;
3. de versie van `creg.json` die in de app is ingebouwd.

### Automatische update

De workflow **CREG-tarieven bijwerken** leest elke maandag de [tabel van de CREG](https://www.creg.be/nl/consumenten/prijzen-en-tarieven/tarief-voor-terugbetaling-thuisladen-bedrijfswagens). Zijn er nieuwe waarden, dan opent hij de pull request "Nieuwe CREG-tarieven". Na het mergen gebruikt de app de nieuwe waarden, zonder dat je een nieuwe APK hoeft te installeren.

Zelf starten: **Actions** → **CREG-tarieven bijwerken** → **Run workflow**.

De workflow faalt, en schrijft niets weg, als:

- de pagina onbereikbaar is of een andere opbouw of eenheid heeft;
- een waarde niet tussen 0,15 en 0,80 €/kWh ligt;
- het tarief voor het huidige kwartaal ontbreekt.

GitHub schakelt geplande workflows in een openbare repo uit na 60 dagen zonder activiteit in de repo. Open dan **Actions** → **CREG-tarieven bijwerken** en klik op **Enable workflow**.
