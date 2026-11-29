#!/usr/bin/env python3
"""Rewrite legacy OGRE .fontdef files so OGRE 1.11's script compiler accepts them (in place).

RoR's OgreCore fonts use the old syntax: a bare font name before each block, and glyphs named by a
literal character (glyph " ..., glyph { ...), which the 1.11 lexer reads as quotes/braces. This:
  - prefixes top-level definitions with the 'font' keyword, and
  - writes single-character glyph names as u<codepoint> (supported by OGRE's FontTranslator).
Idempotent. Usage: fix-fontdefs.py <file.fontdef>...
"""
import re
import sys

GLYPH = re.compile(r'^(\s*)glyph[ \t](.)[ \t]+((?:[-+0-9.eE]+[ \t]+){3}[-+0-9.eE]+)[ \t]*$')


def fix(text):
    out, depth = [], 0
    for line in text.splitlines():
        m = GLYPH.match(line)
        if m:
            line = '%sglyph u%d %s' % (m.group(1), ord(m.group(2)), m.group(3))
        else:
            stripped = line.strip()
            if depth == 0 and stripped and not stripped.startswith(('//', '{', '}', 'font ', 'font\t')):
                line = 'font ' + stripped
            depth += line.count('{') - line.count('}')
        out.append(line)
    return '\n'.join(out) + '\n'


def main(paths):
    for path in paths:
        with open(path, encoding='latin-1', newline='') as f:
            text = f.read().replace('\r\n', '\n')
        fixed = fix(text)
        if fixed != text:
            with open(path, 'w', encoding='latin-1', newline='\n') as f:
                f.write(fixed)
            print('fixed', path)


if __name__ == '__main__':
    main(sys.argv[1:])
