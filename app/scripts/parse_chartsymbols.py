import xml.etree.ElementTree as ET
import json
from collections import defaultdict

def parse_chartsymbols(xml_path):
    tree = ET.parse(xml_path)
    root = tree.getroot()

    # 1. Color tables
    color_tables = {}
    for ct in root.findall('.//color-table'):
        name = ct.attrib.get('name')
        colors = {}
        for c in ct.findall('color'):
            colors[c.attrib['name']] = {
                'r': int(c.attrib['r']),
                'g': int(c.attrib['g']),
                'b': int(c.attrib['b'])
            }
        color_tables[name] = colors

    # 2. Lookups
    lookups = []
    for l in root.findall('.//lookup'):
        lookup = dict(l.attrib)
        for child in l:
            if child.tag == 'attrib-code':
                lookup.setdefault('attrib-codes', []).append(child.text)
            else:
                lookup[child.tag] = child.text
        lookups.append(lookup)

    # 3. Symbols
    symbols = []
    for s in root.findall('.//symbol'):
        symbol = dict(s.attrib)
        for child in s:
            symbol[child.tag] = child.text if child.text else dict(child.attrib)
        symbols.append(symbol)

    # 4. Patterns
    patterns = []
    for p in root.findall('.//pattern'):
        pattern = dict(p.attrib)
        for child in p:
            pattern[child.tag] = child.text if child.text else dict(child.attrib)
        patterns.append(pattern)

    # 5. Line styles
    line_styles = []
    for ls in root.findall('.//line-style'):
        line_style = dict(ls.attrib)
        for child in ls:
            line_style[child.tag] = child.text if child.text else dict(child.attrib)
        line_styles.append(line_style)

    # 6. Optionally: extract other top-level sections if needed
    # ...

    result = {
        'color_tables': color_tables,
        'lookups': lookups,
        'symbols': symbols,
        'patterns': patterns,
        'line_styles': line_styles
    }
    return result

if __name__ == "__main__":
    import sys
    xml_path = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/s57_style/chartsymbols.xml"
    out_path = sys.argv[2] if len(sys.argv) > 2 else "chartsymbols_parsed.json"
    data = parse_chartsymbols(xml_path)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
    print(f"Parsed {xml_path} -> {out_path}")
