#!/usr/bin/env python3
"""Exports the Vortex palettes as Notepad++ theme files (themes/notepad++/*.xml).

Single source of truth: vortex-theme/src/main/res/values*/colors.xml.
Run from the repository root:  python3 tools/gen_npp_themes.py
"""
import os
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "vortex-theme", "src", "main", "res")
OUT = os.path.join(ROOT, "themes", "notepad++")


def colors(path):
    return {c.get("name"): c.text.strip() for c in ET.parse(path).getroot().findall("color")}


light = colors(os.path.join(RES, "values", "colors.xml"))
dark = {**light, **colors(os.path.join(RES, "values-night", "colors.xml"))}
black = {k.replace("vortex_black_", "vortex_"): v for k, v in light.items() if k.startswith("vortex_black_")}
black = {**dark, **black}


def rgb(v):
    """'#AARRGGBB' or '#RRGGBB' -> 'RRGGBB' (alpha dropped; blended over bg when given)."""
    return v.lstrip("#")[-6:].upper()


def blend(fg, bg):
    """Blend a #AARRGGBB colour over an opaque background (Notepad++ has no alpha)."""
    f = fg.lstrip("#")
    if len(f) != 8:
        return rgb(fg)
    a = int(f[:2], 16) / 255
    b = rgb(bg)
    out = ""
    for i in range(3):
        fc = int(f[2 + i * 2: 4 + i * 2], 16)
        bc = int(b[i * 2: i * 2 + 2], 16)
        out += "%02X" % round(fc * a + bc * (1 - a))
    return out


# Scintilla style IDs per Notepad++ lexer -> Vortex token
C_LIKE = [(11, "DEFAULT", "text"), (5, "INSTRUCTION WORD", "keyword"), (16, "TYPE WORD", "type"),
          (4, "NUMBER", "number"), (6, "STRING", "string"), (7, "CHARACTER", "string"),
          (10, "OPERATOR", "operator"), (9, "PREPROCESSOR", "attr"), (1, "COMMENT", "comment"),
          (2, "COMMENT LINE", "comment"), (3, "COMMENT DOC", "comment"), (15, "COMMENT LINE DOC", "comment"),
          (17, "COMMENT DOC KEYWORD", "keyword"), (13, "VERBATIM", "string"), (14, "REGEX", "string")]
LEXERS = {
    "c": ("C", C_LIKE), "cpp": ("C++", C_LIKE), "java": ("Java", C_LIKE), "cs": ("C#", C_LIKE),
    "javascript.js": ("JavaScript", C_LIKE), "typescript": ("TypeScript", C_LIKE), "go": ("Go", C_LIKE),
    "rc": ("RC", C_LIKE),
    "python": ("Python", [(0, "DEFAULT", "text"), (1, "COMMENTLINE", "comment"), (2, "NUMBER", "number"),
                          (3, "STRING", "string"), (4, "CHARACTER", "string"), (5, "KEYWORDS", "keyword"),
                          (6, "TRIPLE", "string"), (7, "TRIPLEDOUBLE", "string"), (8, "CLASSNAME", "type"),
                          (9, "DEFNAME", "function"), (10, "OPERATOR", "operator"), (11, "IDENTIFIER", "text"),
                          (12, "COMMENTBLOCK", "comment"), (15, "DECORATOR", "attr")]),
    "xml": ("XML", [(0, "DEFAULT", "text"), (1, "TAG", "tag"), (2, "TAGUNKNOWN", "tag"), (3, "ATTRIBUTE", "attr"),
                    (4, "ATTRIBUTEUNKNOWN", "attr"), (5, "NUMBER", "number"), (6, "DOUBLESTRING", "string"),
                    (7, "SINGLESTRING", "string"), (8, "OTHER", "operator"), (9, "COMMENT", "comment"),
                    (10, "ENTITY", "number"), (11, "TAGEND", "tag"), (12, "XMLSTART", "keyword"),
                    (13, "XMLEND", "keyword"), (17, "CDATA", "string")]),
    "html": ("HTML", [(0, "DEFAULT", "text"), (1, "TAG", "tag"), (2, "TAGUNKNOWN", "tag"), (3, "ATTRIBUTE", "attr"),
                      (4, "ATTRIBUTEUNKNOWN", "attr"), (5, "NUMBER", "number"), (6, "DOUBLESTRING", "string"),
                      (7, "SINGLESTRING", "string"), (8, "OTHER", "operator"), (9, "COMMENT", "comment"),
                      (10, "ENTITY", "number"), (11, "TAGEND", "tag")]),
    "css": ("CSS", [(0, "DEFAULT", "text"), (1, "TAG", "tag"), (2, "CLASS", "tag"), (3, "PSEUDOCLASS", "tag"),
                    (5, "OPERATOR", "operator"), (6, "IDENTIFIER", "attr"), (8, "VALUE", "number"),
                    (9, "COMMENT", "comment"), (10, "ID", "tag"), (11, "IMPORTANT", "keyword"),
                    (12, "DIRECTIVE", "keyword"), (13, "DOUBLESTRING", "string"), (14, "SINGLESTRING", "string")]),
    "json": ("JSON", [(0, "DEFAULT", "text"), (1, "NUMBER", "number"), (2, "STRING", "string"),
                      (4, "PROPERTYNAME", "attr"), (5, "ESCAPESEQUENCE", "keyword"), (6, "LINECOMMENT", "comment"),
                      (7, "BLOCKCOMMENT", "comment"), (8, "OPERATOR", "operator"), (11, "KEYWORD", "keyword")]),
    "bash": ("Shell", [(0, "DEFAULT", "text"), (2, "COMMENTLINE", "comment"), (3, "NUMBER", "number"),
                       (4, "WORD", "keyword"), (5, "STRING", "string"), (6, "CHARACTER", "string"),
                       (7, "OPERATOR", "operator"), (8, "IDENTIFIER", "text"), (9, "SCALAR", "attr"),
                       (10, "PARAM", "attr"), (11, "BACKTICKS", "function")]),
    "sql": ("SQL", [(0, "DEFAULT", "text"), (1, "COMMENT", "comment"), (2, "COMMENTLINE", "comment"),
                    (4, "NUMBER", "number"), (5, "KEYWORD", "keyword"), (6, "STRING", "string"),
                    (7, "STRING2", "string"), (10, "OPERATOR", "operator"), (16, "KEYWORD2", "type")]),
}


def theme(name, p):
    bg = rgb(p["vortex_ed_background"])
    tok = {
        "text": rgb(p["vortex_ed_text"]), "keyword": rgb(p["vortex_syn_keyword"]), "type": rgb(p["vortex_syn_type"]),
        "string": rgb(p["vortex_syn_string"]), "number": rgb(p["vortex_syn_number"]),
        "comment": rgb(p["vortex_syn_comment"]), "function": rgb(p["vortex_syn_function"]),
        "tag": rgb(p["vortex_syn_tag"]), "attr": rgb(p["vortex_syn_attr"]), "operator": rgb(p["vortex_syn_operator"]),
    }
    root = ET.Element("NotepadPlus")
    root.append(ET.Comment(f" Vortex theme '{name}' for Notepad++ - generated by tools/gen_npp_themes.py (GPL-3.0-or-later) "))
    lexers = ET.SubElement(root, "LexerStyles")
    for lex, (desc, styles) in LEXERS.items():
        lt = ET.SubElement(lexers, "LexerType", name=lex, desc=desc, ext="")
        for sid, sname, t in styles:
            fs = "2" if t == "comment" else ("1" if t == "keyword" else "0")
            ET.SubElement(lt, "WordsStyle", name=sname, styleID=str(sid), fgColor=tok[t], bgColor=bg,
                          fontName="", fontStyle=fs, fontSize="")
    g = ET.SubElement(root, "GlobalStyles")
    gutter_bg = rgb(p["vortex_ed_gutter_bg"])

    def w(n, sid, fg=None, bgc=None, **extra):
        a = {"name": n, "styleID": str(sid)}
        if fg: a["fgColor"] = fg
        if bgc: a["bgColor"] = bgc
        a.update(extra)
        ET.SubElement(g, "WidgetStyle", **a)

    w("Default Style", 32, tok["text"], bg, fontName="Consolas", fontStyle="0", fontSize="10")
    w("Indent guideline style", 37, rgb(p["vortex_ed_gutter_divider"]), bg)
    w("Brace highlight style", 34, rgb(p["vortex_ed_cursor"]), bg, fontStyle="1")
    w("Bad brace colour", 35, "FF3D9A", bg)
    w("Current line background colour", 0, None, blend(p["vortex_ed_current_line"], p["vortex_ed_background"]))
    w("Selected text colour", 0, None, blend(p["vortex_ed_selection"], p["vortex_ed_background"]))
    w("Caret colour", 2069, rgb(p["vortex_ed_cursor"]))
    w("Edge colour", 0, rgb(p["vortex_ed_gutter_divider"]))
    w("Line number margin", 33, rgb(p["vortex_ed_gutter_text"]), gutter_bg)
    w("Fold", 0, rgb(p["vortex_ed_gutter_text"]), gutter_bg)
    w("Fold margin", 0, gutter_bg, gutter_bg)
    w("White space symbol", 0, rgb(p["vortex_ed_gutter_divider"]))
    w("Smart Highlighting", 29, None, rgb(p["vortex_primary_container"]))
    w("Find Mark Style", 31, None, "FF3D9A")
    w("Active tab focused indicator", 0, "00E5FF")
    w("Active tab text", 0, tok["text"])
    w("Inactive tabs", 0, rgb(p["vortex_ed_gutter_text"]), gutter_bg)
    ET.indent(root, space="    ")
    return '<?xml version="1.0" encoding="UTF-8" ?>\n' + ET.tostring(root, encoding="unicode") + "\n"


os.makedirs(OUT, exist_ok=True)
for name, pal in [("Deep Vortex", dark), ("Event Horizon", light), ("Singularity", black)]:
    with open(os.path.join(OUT, name + ".xml"), "w", encoding="utf-8") as f:
        f.write(theme(name, pal))
    print("wrote", os.path.join("themes", "notepad++", name + ".xml"))
