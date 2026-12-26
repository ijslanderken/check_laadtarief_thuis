"""Tests voor update_creg.py. Uitvoeren met: python -m unittest discover tools"""
import datetime
import json
import unittest

import update_creg as creg

RIJ_Q1 = "<tr><th>Q1/2027</th><td>36,16</td><td>41,36</td><td>41,88</td></tr>"
RIJ_Q4 = "<tr><th>Q4/2026</th><td>32,25</td><td>36,88</td><td>37,79</td></tr>"
KOP = "<tr><th>Kwartaal</th><th>Vlaanderen</th><th>Brussel</th><th>Wallonië</th></tr>"


def pagina(rijen=RIJ_Q1 + RIJ_Q4, kop=KOP, bijschrift="End-user Price (c€/kWh)"):
    return (f"<p>tekst</p><table><caption><em>{bijschrift}</em></caption>"
            f"<thead>{kop}</thead><tbody>{rijen}</tbody></table>")


class LeesTabel(unittest.TestCase):
    def test_geldige_pagina(self):
        self.assertEqual(creg.lees_tabel(pagina()), [
            {"begin": "2027-01-01", "einde": "2027-03-31",
             "vlaanderen": 0.3616, "brussel": 0.4136, "wallonie": 0.4188},
            {"begin": "2026-10-01", "einde": "2026-12-31",
             "vlaanderen": 0.3225, "brussel": 0.3688, "wallonie": 0.3779}])

    def test_afwijkende_pagina_geeft_fout(self):
        gevallen = {
            "geen tabel": "<p>Onderhoud</p>",
            "twee tabellen": pagina() + pagina(),
            "andere kolomvolgorde": pagina(kop=KOP.replace("Vlaanderen", "X").replace("Brussel", "Vlaanderen")),
            "andere eenheid": pagina(bijschrift="End-user Price (€/MWh)"),
            "geen rijen": pagina(rijen=""),
            "ontbrekende cel": pagina(rijen=RIJ_Q1.replace("<td>41,36</td>", "")),
            "lege waarde": pagina(rijen=RIJ_Q1.replace("41,36", "")),
            "punt in plaats van komma": pagina(rijen=RIJ_Q1.replace("41,36", "41.36")),
            "onbekend kwartaal": pagina(rijen=RIJ_Q1.replace("Q1/2027", "2027")),
            "te laag": pagina(rijen=RIJ_Q1.replace("41,36", "14,99")),
            "te hoog": pagina(rijen=RIJ_Q1.replace("41,36", "80,01")),
            "kwartaal overgeslagen": pagina(rijen=RIJ_Q1 + RIJ_Q4.replace("Q4", "Q3")),
            "oudste bovenaan": pagina(rijen=RIJ_Q4 + RIJ_Q1),
        }
        for naam, html in gevallen.items():
            with self.subTest(naam), self.assertRaises(creg.CregFout):
                creg.lees_tabel(html)

    def test_grenswaarden_zijn_toegelaten(self):
        rij = "<tr><th>Q2/2027</th><td>15,00</td><td>80,00</td><td>40,0</td></tr>"
        self.assertEqual(creg.lees_tabel(pagina(rijen=rij))[0]["einde"], "2027-06-30")


class Verwerken(unittest.TestCase):
    def test_huidig_kwartaal_verplicht(self):
        tarieven = creg.lees_tabel(pagina())
        creg.controleer_actueel(tarieven, datetime.date(2027, 3, 31))
        with self.assertRaises(creg.CregFout):
            creg.controleer_actueel(tarieven, datetime.date(2027, 4, 1))

    def test_samenvoegen(self):
        nieuw = creg.lees_tabel(pagina())
        ouder = dict(nieuw[1], begin="2026-07-01", einde="2026-09-30")
        gewijzigd = dict(nieuw[1], brussel=0.35)
        samen, wijzigingen = creg.voeg_samen([gewijzigd, ouder], nieuw)
        self.assertEqual(samen, nieuw + [ouder])
        self.assertEqual(len(wijzigingen), 4)
        self.assertIn("2026-10-01 brussel: van 0.3500 naar 0.3688 €/kWh", wijzigingen)

    def test_zonder_wijziging(self):
        nieuw = creg.lees_tabel(pagina())
        self.assertEqual(creg.voeg_samen(nieuw, nieuw), (nieuw, []))

    def test_opmaak_van_creg_json(self):
        inhoud = creg.BESTAND.read_text(encoding="utf-8")
        self.assertEqual(json.dumps(json.loads(inhoud), indent=2, ensure_ascii=False) + "\n", inhoud)


if __name__ == "__main__":
    unittest.main()
