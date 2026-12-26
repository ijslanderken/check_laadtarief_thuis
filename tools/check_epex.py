"""Controleert of Energy-Charts en de reservebron SMARD.de nog antwoorden zoals de app verwacht.

Gebruik:
    python tools/check_epex.py                     vandaag controleren
    python tools/check_epex.py 2026-10-25 ...      bepaalde dagen controleren

Het script stopt met een foutcode als een antwoord niet klopt of als geen enkele bron bereikbaar is.
"""
import datetime
import json
import sys
import time
import urllib.request
from zoneinfo import ZoneInfo

URL = "https://api.energy-charts.info/price?bzn=BE&start={dag}&end={dag}"
SMARD_URL = "https://www.smard.de/app/chart_data/4996/DE/4996_DE_quarterhour_{week}.json"  # 4996 = België
ZONE = ZoneInfo("Europe/Brussels")
EENHEID = "EUR / MWh"
KWARTIER = 900  # seconden
POGINGEN = 3
WACHTTIJD = 40  # seconden tussen aanvragen; Energy-Charts laat er 2 per minuut toe


class EpexFout(Exception):
    """Het antwoord is niet zoals verwacht."""


class Onbereikbaar(EpexFout):
    """De bron geeft tijdelijk geen antwoord."""


def middernacht(dag):
    return int(datetime.datetime.combine(dag, datetime.time(), ZONE).timestamp())


def controleer(antwoord, dag):
    """Controleert het antwoord voor één dag en geeft de prijzen in €/MWh terug."""
    if not isinstance(antwoord, dict):
        raise EpexFout("het antwoord is geen JSON-object")
    for veld in ("unix_seconds", "price"):
        if not isinstance(antwoord.get(veld), list):
            raise EpexFout(f"veld '{veld}' ontbreekt of is geen lijst; velden: {sorted(antwoord)}")
    if antwoord.get("unit") != EENHEID:
        raise EpexFout(f"eenheid is '{antwoord.get('unit')}' in plaats van '{EENHEID}'")
    if antwoord.get("deprecated"):
        raise EpexFout("Energy-Charts meldt dat deze API verdwijnt (deprecated)")

    tijden, prijzen = antwoord["unix_seconds"], antwoord["price"]
    if len(tijden) != len(prijzen):
        raise EpexFout(f"{len(tijden)} tijdstippen maar {len(prijzen)} prijzen")
    # 92, 96 of 100 kwartieren, afhankelijk van zomer- en wintertijd.
    verwacht = list(range(middernacht(dag), middernacht(dag + datetime.timedelta(days=1)), KWARTIER))
    if tijden != verwacht:
        raise EpexFout(f"{len(tijden)} tijdstippen die niet overeenkomen met de "
                       f"{len(verwacht)} kwartieren van {dag}")
    ongeldig = [p for p in prijzen if isinstance(p, bool) or not isinstance(p, (int, float))]
    if ongeldig:
        raise EpexFout(f"{len(ongeldig)} van {len(prijzen)} prijzen ontbreken of zijn geen getal")
    return prijzen


def controleer_smard(antwoord, dag):
    """Haalt één dag uit een weekbestand van SMARD en geeft de prijzen in €/MWh terug."""
    reeks = antwoord.get("series") if isinstance(antwoord, dict) else None
    if not isinstance(reeks, list) or not all(isinstance(r, list) and len(r) == 2 for r in reeks):
        raise EpexFout("veld 'series' ontbreekt of heeft een andere vorm")
    begin, einde = middernacht(dag), middernacht(dag + datetime.timedelta(days=1))
    rijen = [r for r in reeks if begin <= r[0] / 1000 < einde]
    # SMARD vermeldt geen eenheid; de vergelijking met Energy-Charts vangt een wijziging op.
    return controleer({"unix_seconds": [r[0] / 1000 for r in rijen], "price": [r[1] for r in rijen],
                       "unit": EENHEID}, dag)


def smard_url(dag):
    return SMARD_URL.format(week=middernacht(dag - datetime.timedelta(days=dag.weekday())) * 1000)


def vergelijk(eerste, tweede):
    verschillen = sum(abs(a - b) > 0.011 for a, b in zip(eerste, tweede))
    if verschillen:
        raise EpexFout(f"Energy-Charts en SMARD verschillen in {verschillen} kwartieren")


def haal_op(url):
    verzoek = urllib.request.Request(url, headers={"User-Agent": "epex-controle"})
    for poging in range(1, POGINGEN + 1):
        try:
            with urllib.request.urlopen(verzoek, timeout=30) as antwoord:
                return json.load(antwoord)
        except ValueError as fout:
            raise EpexFout(f"het antwoord is geen geldige JSON: {fout}") from fout
        except OSError as fout:
            code = getattr(fout, "code", None)
            if code and 400 <= code < 500 and code != 429:
                raise EpexFout(f"het adres werkt niet meer of heeft geen gegevens: {fout}") from fout
            if poging == POGINGEN:
                raise Onbereikbaar(f"niet bereikbaar na {POGINGEN} pogingen: {fout}") from fout
            time.sleep(WACHTTIJD)


def controleer_dag(dag):
    """Controleert beide bronnen voor een dag en geeft het aantal fouten terug."""
    bronnen = (("Energy-Charts", URL.format(dag=dag), controleer), ("SMARD", smard_url(dag), controleer_smard))
    gelukt, fouten = [], 0
    for naam, url, controle in bronnen:
        try:
            prijzen = controle(haal_op(url), dag)
            gelukt.append(prijzen)
            print(f"{dag} {naam}: in orde, {len(prijzen)} kwartieren, van {min(prijzen)} tot {max(prijzen)} €/MWh")
        except Onbereikbaar as fout:
            # Geen fout zolang de andere bron werkt: de app schakelt dan zelf over.
            print(f"::warning::{dag} {naam}: {fout}")
        except EpexFout as fout:
            print(f"::error::{dag} {naam}: {fout}")
            fouten += 1
    if not gelukt and not fouten:
        print(f"::error::{dag}: geen enkele bron is bereikbaar")
        fouten += 1
    if len(gelukt) == 2:
        try:
            vergelijk(*gelukt)
        except EpexFout as fout:
            print(f"::error::{dag}: {fout}")
            fouten += 1
    return fouten


def main(argumenten):
    dagen = [datetime.date.fromisoformat(a) for a in argumenten]
    fouten = 0
    for nummer, dag in enumerate(dagen or [datetime.datetime.now(ZONE).date()]):
        if nummer:
            time.sleep(WACHTTIJD)
        fouten += controleer_dag(dag)
    return 1 if fouten else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
