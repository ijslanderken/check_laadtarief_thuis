# Laadprijs

Android-app die de Belgische EPEX day-ahead kwartierprijzen omrekent naar je eigen tarief en vergelijkt met het CREG-tarief voor de terugbetaling van thuisladen met een bedrijfswagen.

Jouw prijs = (A × EPEX + B + C) × D + E. De waarden A tot E stel je in de app in via Instellingen.

De enige externe bibliotheek is `androidx.work:work-runtime-ktx` (WorkManager), voor de dagelijkse melding.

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

## EPEX-prijzen

De kwartierprijzen komen van [Energy-Charts](https://www.energy-charts.info/) van Fraunhofer ISE, met gegevens van Bundesnetzagentur | SMARD.de (licentie [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/deed.nl)). De API laat 2 aanvragen per minuut toe; daarom onthoudt de app opgehaalde dagen tot je ze afsluit. De app rekent ze om van €/MWh naar €/kWh.

### Reservebron

Geeft Energy-Charts een fout, geen antwoord of een onbruikbaar antwoord, dan haalt de app de prijzen meteen bij [SMARD.de](https://www.smard.de/) van de Bundesnetzagentur. Dat zijn dezelfde Belgische day-ahead kwartierprijzen. Onder de grafiek staat welke bron gebruikt is. Ook de dagelijkse melding werkt met de reservebron. Er is geen sleutel of account nodig.

Goed om te weten:

- De app gebruikt de gegevensbestanden achter de grafieken van SMARD.de. Die zijn openbaar, maar niet officieel als API gedocumenteerd en kunnen dus zonder aankondiging wijzigen.
- De gegevens vallen onder CC BY 4.0. SMARD.de meldt wel dat het de licentie voor groothandelsprijzen [opnieuw bekijkt](https://www.smard.de/en/datennutzung).

### Dagelijkse controle

De workflow **EPEX-prijzen controleren** controleert elke dag beide bronnen. Hij faalt, en GitHub stuurt je dan een e-mail, als:

- geen van beide bronnen na drie pogingen bereikbaar is;
- het adres, de velden of de eenheid van een bron gewijzigd zijn;
- de prijzen van vandaag niet precies 96 kwartieren bevatten (92 of 100 op de dagen met zomer- en wintertijd);
- de twee bronnen verschillende prijzen geven.

Is maar één bron onbereikbaar, dan geeft de workflow enkel een waarschuwing, want de app schakelt zelf over.

Een dag zelf controleren kan met `python tools/check_epex.py 2026-10-25`.

## Melding voor de prijzen van morgen

De app kijkt elke dag vanaf 12:45 (Belgische tijd) of de prijzen van morgen er zijn, en probeert het tot 18:00 elke 15 minuten opnieuw. Je krijgt hoogstens één melding per dag, zonder geluid of trillen, en alleen als alle kwartieren beschikbaar zijn. De planning blijft bestaan na een herstart van de telefoon.

**De timing is niet exact.** Android stelt achtergrondtaken uit om de batterij te sparen (Doze), vooral als de telefoon lang stil ligt. De melding kan daardoor later komen dan de prijzen. Komt ze vaak veel te laat, zet dan in de Android-instellingen het batterijgebruik van Laadprijs op **Onbeperkt**.

In Instellingen kun je de melding uitzetten en met **Test melding** meteen uitproberen. De test gebruikt je bewaarde instellingen, en de prijzen van vandaag zolang die van morgen er niet zijn. Op Android 13 en hoger moet je meldingen eenmalig toestaan.

## App-icoon vervangen

Het icoon wordt gemaakt uit `icon.png` (vierkant, het logo op een egale achtergrond). Vervang dat bestand en voer dit uit, met Python 3:

```
python -m pip install pillow
python tools/make_icons.py
```

Bekijk daarna `docs/icoon-voorbeeld.png` en commit de gewijzigde bestanden. Pillow is alleen nodig voor dit script, niet voor de app.

De kleuren van de app zelf staan los van het icoon, in `src/main/res/values/colors.xml`.

## Geplande workflows
GitHub schakelt geplande workflows in een openbare repo uit na 60 dagen zonder activiteit in de repo. Open dan de workflow onder **Actions** en klik op **Enable workflow**.
