"""Supply the Android overlay resources to standalone Chromium fixtures."""
import json
from pathlib import Path
import re
from xml.etree import ElementTree


def localize(script, locale="ru"):
    res = Path(__file__).resolve().parents[1] / "app/src/main/res"
    directory = "values" if locale == "en" else f"values-{locale}"
    strings = {item.attrib["name"]: item.text
               for file in (res / directory).glob("*.xml")
               for item in ElementTree.parse(file).findall("string")}
    keys = set(re.findall(r"\bttText\.(\w+)", script)) - {"catalogLanguage"}
    labels = json.dumps({key: strings[key] for key in keys})
    return "((ttText) => {\n" + script + "\n})(" + labels + ");"
