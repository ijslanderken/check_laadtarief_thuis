"""Maakt het app-icoon uit icon.png.

Gebruik (Python 3 met Pillow, te installeren met: python -m pip install pillow):
    python tools/make_icons.py

Het script schrijft, in src/main/res:
    values/ic_launcher_background.xml           achtergrondkleur, gelezen uit een hoekpixel
    mipmap-*/ic_launcher_foreground.png         logo op een transparante achtergrond
    mipmap-*/ic_launcher_monochrome.png         vorm van het logo voor thema-iconen (Android 13+)
en docs/icoon-voorbeeld.png met het icoon rond, vierkant, afgerond en als thema-icoon.

icon.png moet vierkant zijn, met het logo op een egale achtergrond.
"""
from collections import Counter
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

MAP = Path(__file__).resolve().parent.parent
RES = MAP / "src/main/res"
DICHTHEDEN = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}

CANVAS_DP = 108    # volledige laag van een adaptive icon
ZICHTBAAR_DP = 72  # wat een launcher hoogstens toont
VEILIG_DP = 66     # cirkel die in elke vorm zichtbaar blijft
MARGE = 0.96       # blijf net binnen de veilige zone

# Kleurverschil met de achtergrond: daaronder doorzichtig, daarboven dekkend.
VERSCHIL_LEEG, VERSCHIL_VOL = 16, 36


def maak_logo(bron, achtergrond):
    """Maakt de achtergrond doorzichtig; over de achtergrondkleur gelegd blijft het beeld gelijk."""
    kanalen = ImageChops.difference(bron, Image.new("RGB", bron.size, achtergrond)).split()
    verschil = ImageChops.lighter(ImageChops.lighter(kanalen[0], kanalen[1]), kanalen[2])
    alfa = verschil.point(lambda v: max(0, min(255, round(
        255 * (v - VERSCHIL_LEEG) / (VERSCHIL_VOL - VERSCHIL_LEEG)))))
    pixels = [
        tuple(max(0, min(255, round(g + (k - g) * 255 / a))) for k, g in zip(kleur, achtergrond)) + (a,)
        if a else achtergrond + (0,)
        for kleur, a in zip(bron.getdata(), alfa.getdata())]
    logo = Image.new("RGBA", bron.size)
    logo.putdata(pixels)
    return logo


def straal(logo, midden):
    """Afstand van het midden tot het verste zichtbare punt."""
    breedte = logo.width
    return max(((i % breedte - midden[0]) ** 2 + (i // breedte - midden[1]) ** 2) ** 0.5
               for i, a in enumerate(logo.getchannel("A").getdata()) if a > 128)


def maak_laag(logo, midden, schaal, grootte):
    """Zet het logo gecentreerd op een vierkant canvas van `grootte` pixels."""
    # Voorvermenigvuldigen met alfa voorkomt donkere of lichte randen bij het verkleinen.
    klein = logo.convert("RGBa").resize(
        (round(logo.width * schaal), round(logo.height * schaal)), Image.LANCZOS).convert("RGBA")
    laag = Image.new("RGBA", (grootte, grootte))
    laag.paste(klein, (round(grootte / 2 - midden[0] * schaal), round(grootte / 2 - midden[1] * schaal)))
    return laag


def maak_vorm(logo):
    """Wit silhouet van het logo, met dunne naden tussen de kleurvlakken gedicht."""
    wit = Image.new("RGBA", logo.size, (255, 255, 255, 0))
    wit.putalpha(logo.getchannel("A").filter(ImageFilter.MaxFilter(9)).filter(ImageFilter.MinFilter(9)))
    return wit


def maak_voorbeeld(voorgrond, monochroom, achtergrond):
    canvas = voorgrond.width
    zijde = round(canvas * ZICHTBAAR_DP / CANVAS_DP)
    rand = (canvas - zijde) // 2
    tint = Image.new("RGBA", voorgrond.size, (190, 215, 235, 255))
    lagen = [(achtergrond, voorgrond)] * 3 + [((35, 60, 80), Image.composite(tint, monochroom, monochroom))]
    hoeken = [zijde / 2, 0, zijde * 0.22, zijde / 2]
    tussen = 32
    blad = Image.new("RGB", (4 * zijde + 5 * tussen, zijde + 2 * tussen), (236, 239, 241))
    for i, ((kleur, laag), hoek) in enumerate(zip(lagen, hoeken)):
        beeld = Image.new("RGBA", laag.size, tuple(kleur) + (255,))
        beeld.alpha_composite(laag)
        masker = Image.new("L", (zijde * 4, zijde * 4))
        ImageDraw.Draw(masker).rounded_rectangle((0, 0, zijde * 4 - 1, zijde * 4 - 1), hoek * 4, fill=255)
        blad.paste(beeld.crop((rand, rand, rand + zijde, rand + zijde)).convert("RGB"),
                   (tussen + i * (zijde + tussen), tussen), masker.resize((zijde, zijde), Image.LANCZOS))
    return blad


def main():
    bron = Image.open(MAP / "icon.png").convert("RGB")
    if bron.width != bron.height:
        raise SystemExit(f"icon.png moet vierkant zijn, maar is {bron.width}x{bron.height}")
    achtergrond = bron.getpixel((0, 0))
    hexkleur = "#{:02X}{:02X}{:02X}".format(*achtergrond)

    logo = maak_logo(bron, achtergrond)
    kader = logo.getchannel("A").point(lambda a: 255 if a > 128 else 0).getbbox()
    if kader is None:
        raise SystemExit("geen logo gevonden: alles lijkt op de achtergrondkleur")
    midden = ((kader[0] + kader[2]) / 2, (kader[1] + kader[3]) / 2)
    verste = straal(logo, midden)
    vorm = maak_vorm(logo)

    lagen = {}
    for naam, factor in DICHTHEDEN.items():
        schaal = VEILIG_DP / 2 * MARGE * factor / verste
        grootte = round(CANVAS_DP * factor)
        lagen[naam] = maak_laag(logo, midden, schaal, grootte), maak_laag(vorm, midden, schaal, grootte)
        doel = RES / f"mipmap-{naam}"
        doel.mkdir(parents=True, exist_ok=True)
        lagen[naam][0].save(doel / "ic_launcher_foreground.png", optimize=True)
        lagen[naam][1].save(doel / "ic_launcher_monochrome.png", optimize=True)

    (RES / "values/ic_launcher_background.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<!-- Gemaakt door tools/make_icons.py -->\n"
        f'<resources>\n    <color name="ic_launcher_background">{hexkleur}</color>\n</resources>\n',
        encoding="utf-8")
    (MAP / "docs").mkdir(exist_ok=True)
    maak_voorbeeld(*lagen["xxxhdpi"], achtergrond).save(MAP / "docs/icoon-voorbeeld.png", optimize=True)

    grootste = lagen["xxxhdpi"][0]
    print(f"achtergrond (hoekpixel): {hexkleur}")
    print(f"verste punt van het logo: {straal(grootste, (216, 216)) / 4:.1f} dp van het midden, "
          f"veilig tot {VEILIG_DP / 2:.0f} dp")
    kleuren = Counter(p[:3] for p in logo.getdata() if p[3] == 255)
    print("meest voorkomende kleuren:", ", ".join(
        "#{:02X}{:02X}{:02X} ({})".format(*k, n) for k, n in kleuren.most_common(12)))


if __name__ == "__main__":
    main()
