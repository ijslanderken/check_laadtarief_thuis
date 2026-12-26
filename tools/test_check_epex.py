"""Tests voor check_epex.py. Uitvoeren met: python -m unittest discover tools"""
import datetime
import unittest

import check_epex as epex

DAG = datetime.date(2026, 12, 26)


def antwoord(dag=DAG, aantal=96, **anders):
    begin = epex.middernacht(dag)
    return {"unix_seconds": [begin + i * 900 for i in range(aantal)],
            "price": [50.0 + i for i in range(aantal)],
            "unit": "EUR / MWh", "deprecated": False, **anders}


class Controleer(unittest.TestCase):
    def test_aantal_kwartieren(self):
        for dag, aantal in ((DAG, 96), (datetime.date(2026, 3, 29), 92), (datetime.date(2026, 10, 25), 100)):
            with self.subTest(dag=dag):
                self.assertEqual(len(epex.controleer(antwoord(dag, aantal), dag)), aantal)

    def test_negatieve_en_gehele_prijzen(self):
        self.assertEqual(min(epex.controleer(antwoord(price=[-10] * 96), DAG)), -10)

    def test_afwijkend_antwoord_geeft_fout(self):
        zonder_prijs = antwoord()
        del zonder_prijs["price"]
        gevallen = {
            "geen object": [],
            "veld ontbreekt": zonder_prijs,
            "andere eenheid": antwoord(unit="EUR / kWh"),
            "geen eenheid": antwoord(unit=None),
            "verdwijnt": antwoord(deprecated=True),
            "leeg": antwoord(aantal=0),
            "kwartier te weinig": antwoord(aantal=95),
            "wintertijd op gewone dag": antwoord(aantal=100),
            "uurwaarden": antwoord(unix_seconds=[epex.middernacht(DAG) + i * 3600 for i in range(24)],
                                   price=[1.0] * 24),
            "andere dag": antwoord(DAG - datetime.timedelta(days=1)),
            "ongelijke lengte": antwoord(price=[1.0] * 95),
            "lege prijs": antwoord(price=[None] + [1.0] * 95),
            "prijs als tekst": antwoord(price=["1.0"] * 96),
        }
        for naam, inhoud in gevallen.items():
            with self.subTest(naam), self.assertRaises(epex.EpexFout):
                epex.controleer(inhoud, DAG)


if __name__ == "__main__":
    unittest.main()
