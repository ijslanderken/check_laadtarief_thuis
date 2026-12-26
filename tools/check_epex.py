"""Controleert of de prijzen-API van Energy-Charts nog antwoordt zoals de app verwacht.

Gebruik:
    python tools/check_epex.py                     vandaag controleren
    python tools/check_epex.py 2026-10-25 ...      bepaalde dagen controleren

Het script stopt met een foutcode als een antwoord niet klopt.
"""
import datetime
import json
import sys
import time
import urllib.request
from zoneinfo import ZoneInfo

URL = "https://api.energy-charts.info/price?bzn=BE&start={dag}&end={dag}"
ZONE = ZoneInfo("Europe/Brussels")
EENHEID = "EUR / MWh"
KWARTIER = 900  # seconden
POGINGEN = 3
WACHTTIJD = 40  # seconden tussen aanvragen; de API laat er 2 per minuut toe


class EpexFout(Exception):
    """Het antwoord is niet zoals verwacht."""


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


def haal_op(dag):
    verzoek = urllib.request.Request(URL.format(dag=dag), headers={"User-Agent": "epex-controle"})
    for poging in range(1, POGINGEN + 1):
        try:
            with urllib.request.urlopen(verzoek, timeout=30) as antwoord:
                return json.load(antwoord)
        except ValueError as fout:
            raise EpexFout(f"het antwoord is geen geldige JSON: {fout}") from fout
        except OSError as fout:
            if poging == POGINGEN:
                raise EpexFout(f"API niet bereikbaar na {POGINGEN} pogingen: {fout}") from fout
            time.sleep(WACHTTIJD)


def main(argumenten):
    dagen = [datetime.date.fromisoformat(a) for a in argumenten]
    fouten = 0
    for nummer, dag in enumerate(dagen or [datetime.datetime.now(ZONE).date()]):
        if nummer:
            time.sleep(WACHTTIJD)
        try:
            prijzen = controleer(haal_op(dag), dag)
            print(f"{dag}: in orde, {len(prijzen)} kwartieren, "
                  f"van {min(prijzen)} tot {max(prijzen)} €/MWh")
        except EpexFout as fout:
            print(f"::error::EPEX-controle {dag}: {fout}")
            fouten += 1
    return 1 if fouten else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
