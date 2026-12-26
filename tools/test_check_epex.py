"""Tests voor check_epex.py. Uitvoeren met: python -m unittest discover tools"""
import datetime
import unittest
from unittest import mock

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


def week(dag=DAG, dagen=7):
    maandag = dag - datetime.timedelta(days=dag.weekday())
    begin, einde = epex.middernacht(maandag), epex.middernacht(maandag + datetime.timedelta(days=dagen))
    return {"meta_data": {}, "series": [[t * 1000, 50.0 + i % 96] for i, t in enumerate(range(begin, einde, 900))]}


class Smard(unittest.TestCase):
    def test_dag_uit_weekbestand(self):
        for dag, aantal in ((DAG, 96), (datetime.date(2026, 3, 29), 92), (datetime.date(2026, 10, 25), 100)):
            with self.subTest(dag=dag):
                self.assertEqual(len(epex.controleer_smard(week(dag), dag)), aantal)

    def test_weekadres(self):
        self.assertIn("_1797807600000.json", epex.smard_url(DAG))
        self.assertIn("_1792360800000.json", epex.smard_url(datetime.date(2026, 10, 25)))

    def test_afwijkend_antwoord_geeft_fout(self):
        leeg = week()
        leeg["series"][-1][1] = None
        zondag = DAG + datetime.timedelta(days=1)
        for naam, inhoud in {"geen object": [], "geen reeks": {}, "andere vorm": {"series": [1]},
                             "dag ontbreekt": week(dagen=6), "lege prijs": leeg}.items():
            with self.subTest(naam), self.assertRaises(epex.EpexFout):
                epex.controleer_smard(inhoud, zondag)


class Dag(unittest.TestCase):
    def fouten(self, charts, smard):
        def haal(url):
            uit = smard if "smard" in url else charts
            if isinstance(uit, Exception):
                raise uit
            return uit
        with mock.patch.object(epex, "haal_op", haal), mock.patch("builtins.print"):
            return epex.controleer_dag(DAG)

    def test_combinaties(self):
        goed = antwoord()
        reserve = week()
        for i, rij in enumerate(r for r in reserve["series"] if r[0] // 1000 in goed["unix_seconds"]):
            rij[1] = goed["price"][i]
        weg, kapot = epex.Onbereikbaar("503"), epex.EpexFout("anders")
        self.assertEqual(self.fouten(goed, reserve), 0)
        self.assertEqual(self.fouten(weg, reserve), 0)
        self.assertEqual(self.fouten(goed, weg), 0)
        self.assertEqual(self.fouten(weg, weg), 1)
        self.assertEqual(self.fouten(kapot, reserve), 1)
        self.assertEqual(self.fouten(antwoord(price=[1.0] * 96), reserve), 1)


if __name__ == "__main__":
    unittest.main()
