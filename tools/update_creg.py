"""Werkt src/main/assets/creg.json bij met de tarieven op de website van de CREG.

Gebruik:
    python tools/update_creg.py                 bestand bijwerken
    python tools/update_creg.py --controleer    alleen controleren, niets wegschrijven

Met --samenvatting BESTAND komt er een beschrijving van de wijzigingen in BESTAND.
Bij elke twijfel stopt het script met een foutcode en blijft creg.json ongewijzigd.
"""
import argparse
import datetime
import json
import re
import sys
import time
import urllib.request
from decimal import Decimal
from html.parser import HTMLParser
from pathlib import Path
from zoneinfo import ZoneInfo

URL = ("https://www.creg.be/nl/consumenten/prijzen-en-tarieven/"
       "tarief-voor-terugbetaling-thuisladen-bedrijfswagens")
BESTAND = Path(__file__).resolve().parent.parent / "src/main/assets/creg.json"
KOPPEN = ["Kwartaal", "Vlaanderen", "Brussel", "Wallonië"]
GEWESTEN = ["vlaanderen", "brussel", "wallonie"]
EENHEID = "c€/kWh"
MINIMUM, MAXIMUM = Decimal("0.15"), Decimal("0.80")  # €/kWh


class CregFout(Exception):
    """De pagina of de waarden zijn niet zoals verwacht."""


class TabelLezer(HTMLParser):
    """Verzamelt per tabel het bijschrift en de tekst van alle cellen."""

    def __init__(self):
        super().__init__()
        self.tabellen = []
        self.doel = None

    def handle_starttag(self, tag, attrs):
        if tag == "table":
            self.tabellen.append({"bijschrift": [], "rijen": []})
        elif not self.tabellen:
            return
        elif tag == "caption":
            self.doel = self.tabellen[-1]["bijschrift"]
        elif tag == "tr":
            self.tabellen[-1]["rijen"].append([])
        elif tag in ("td", "th") and self.tabellen[-1]["rijen"]:
            self.doel = []
            self.tabellen[-1]["rijen"][-1].append(self.doel)

    def handle_endtag(self, tag):
        if tag in ("caption", "td", "th", "table"):
            self.doel = None

    def handle_data(self, data):
        if self.doel is not None:
            self.doel.append(data)


def tekst(delen):
    return " ".join("".join(delen).split())


def lees_tabel(html):
    """Geeft de tarieven op de pagina als lijst, nieuwste kwartaal eerst."""
    lezer = TabelLezer()
    lezer.feed(html)
    passend = []
    for tabel in lezer.tabellen:
        rijen = [[tekst(cel) for cel in rij] for rij in tabel["rijen"]]
        if rijen and rijen[0] == KOPPEN:
            passend.append((tekst(tabel["bijschrift"]), rijen[1:]))
    if len(passend) != 1:
        raise CregFout(f"{len(passend)} tabellen met de koppen {KOPPEN} gevonden, 1 verwacht")
    bijschrift, rijen = passend[0]
    if EENHEID not in bijschrift:
        raise CregFout(f"eenheid {EENHEID} niet gevonden in het bijschrift '{bijschrift}'")
    if not rijen:
        raise CregFout("de tabel bevat geen kwartalen")
    tarieven = [lees_rij(rij) for rij in rijen]
    for nieuwer, ouder in zip(tarieven, tarieven[1:]):
        dag_na = datetime.date.fromisoformat(ouder["einde"]) + datetime.timedelta(days=1)
        if dag_na.isoformat() != nieuwer["begin"]:
            raise CregFout(f"kwartalen sluiten niet aan: {ouder['begin']} en {nieuwer['begin']}")
    return tarieven


def lees_rij(rij):
    if len(rij) != len(KOPPEN):
        raise CregFout(f"rij met {len(rij)} cellen: {rij}")
    kwartaal = re.fullmatch(r"Q([1-4])/(20\d\d)", rij[0])
    if not kwartaal:
        raise CregFout(f"onbekend kwartaal '{rij[0]}'")
    nummer, jaar = int(kwartaal[1]), int(kwartaal[2])
    begin = datetime.date(jaar, 3 * nummer - 2, 1)
    volgend = datetime.date(jaar + nummer // 4, 3 * nummer % 12 + 1, 1)
    tarief = {"begin": begin.isoformat(),
              "einde": (volgend - datetime.timedelta(days=1)).isoformat()}
    for gewest, cel in zip(GEWESTEN, rij[1:]):
        if not re.fullmatch(r"\d{1,3},\d{1,4}", cel):
            raise CregFout(f"{rij[0]} {gewest}: '{cel}' is geen getal")
        waarde = Decimal(cel.replace(",", ".")) / 100
        if not MINIMUM <= waarde <= MAXIMUM:
            raise CregFout(f"{rij[0]} {gewest}: {waarde} €/kWh ligt niet tussen {MINIMUM} en {MAXIMUM}")
        tarief[gewest] = float(waarde)
    return tarief


def controleer_actueel(tarieven, vandaag):
    if tarieven[0]["einde"] < vandaag.isoformat():
        raise CregFout(f"geen tarief voor het huidige kwartaal; het nieuwste begint op {tarieven[0]['begin']}")


def voeg_samen(bestaand, nieuw):
    """Voegt de tarieven samen en beschrijft de wijzigingen. Oudere kwartalen blijven bewaard."""
    per_begin = {t["begin"]: t for t in bestaand}
    wijzigingen = []
    for tarief in nieuw:
        oud = per_begin.get(tarief["begin"])
        if oud == tarief:
            continue
        for gewest in GEWESTEN:
            if oud is None:
                wijzigingen.append(f"{tarief['begin']} {gewest}: nieuw, {tarief[gewest]:.4f} €/kWh")
            elif oud[gewest] != tarief[gewest]:
                wijzigingen.append(f"{tarief['begin']} {gewest}: van {oud[gewest]:.4f} "
                                   f"naar {tarief[gewest]:.4f} €/kWh")
        per_begin[tarief["begin"]] = tarief
    return sorted(per_begin.values(), key=lambda t: t["begin"], reverse=True), wijzigingen


def haal_pagina_op():
    verzoek = urllib.request.Request(URL, headers={"User-Agent": "Mozilla/5.0 (creg-update)"})
    for poging in range(3):
        try:
            with urllib.request.urlopen(verzoek, timeout=30) as antwoord:
                return antwoord.read().decode("utf-8")
        except OSError as fout:
            if poging == 2:
                raise CregFout(f"pagina niet bereikbaar: {fout}") from fout
            time.sleep(10)


def main():
    opties = argparse.ArgumentParser(description="Werk creg.json bij.")
    opties.add_argument("--controleer", action="store_true")
    opties.add_argument("--samenvatting", type=Path)
    opties = opties.parse_args()

    tarieven = lees_tabel(haal_pagina_op())
    controleer_actueel(tarieven, datetime.datetime.now(ZoneInfo("Europe/Brussels")).date())
    inhoud = json.loads(BESTAND.read_text(encoding="utf-8"))
    inhoud["tarieven"], wijzigingen = voeg_samen(inhoud["tarieven"], tarieven)

    print(f"{len(tarieven)} kwartalen gelezen, nieuwste begint op {tarieven[0]['begin']}")
    print("\n".join(wijzigingen) or "Geen wijzigingen")
    if opties.controleer or not wijzigingen:
        return
    BESTAND.write_text(json.dumps(inhoud, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    if opties.samenvatting:
        opties.samenvatting.write_text(
            "Nieuwe waarden van de CREG. Vergelijk ze met de "
            f"[tabel op de website]({URL}) voor je merget.\n\n"
            + "\n".join(f"- {w}" for w in wijzigingen) + "\n", encoding="utf-8")


if __name__ == "__main__":
    try:
        main()
    except CregFout as fout:
        print(f"::error::CREG-update gestopt: {fout}")
        sys.exit(1)
