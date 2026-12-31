#!/usr/bin/env python3
"""Generates app/src/main/res/raw/fiat_catalog.json: the fiat currencies a user may search and add.

Inputs
  --dataset  the CC0 fawazahmed0/exchange-api `usd.min.json` (the table the app derives fiats from)
  Requires the `babel` package (CLDR names, active-currency status and territories).

Rules
  * Only ISO 4217 currencies that are active (CLDR tender, no end date) AND present in the dataset.
    Historical codes (ATS, BEF, ...) and crypto codes in the dataset are dropped.
  * Excluded: USD (the anchor), IRR (the app prices Iran in Toman), and the built-in fiats of
    MarketPriceMapper.SUPPORTED_FIATS (they are already in the catalog and must not be duplicated).
  * Names come from CLDR (fa and en). The flag is the flag of the first active territory of the code.

Output: a JSON array sorted by code, one object per currency {code, nameFa, nameEn, symbol, flag}.
Re-run it whenever the dataset or the exclusion list changes, and commit the result.
"""
import argparse
import json
import sys

from babel import Locale
from babel.core import get_global

# Keep in sync with MarketPriceMapper.SUPPORTED_FIATS. UserFiatCatalogTest checks the bundled file against the built-ins.
BUILT_IN_FIATS = {"EUR", "AED", "GBP", "KWD", "TRY", "CAD", "CHF", "CNY", "AUD", "JPY", "SAR", "IQD", "AFN"}
EXCLUDED = {"USD", "IRR"} | BUILT_IN_FIATS


def flag_for(code, territories_by_currency):
    for territory in territories_by_currency.get(code, []):
        if len(territory) == 2 and territory.isalpha() and territory != "001":
            return "".join(chr(0x1F1E6 + ord(ch) - ord("A")) for ch in territory)
    return "\U0001F4B1"  # generic currency sign when no single territory exists


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dataset", required=True)
    parser.add_argument("--out", required=True)
    args = parser.parse_args()

    with open(args.dataset, encoding="utf-8") as fh:
        table = json.load(fh)["usd"]
    dataset_codes = {k.upper() for k in table if len(k) == 3 and k.isalpha()}

    fa = Locale.parse("fa").currencies
    en = Locale.parse("en").currencies

    active = set()
    territories_by_currency = {}
    for territory, entries in get_global("territory_currencies").items():
        for entry in entries:
            code, _start, end, tender = entry[0], entry[1], entry[2], entry[3]
            if tender and end is None:
                active.add(code)
                territories_by_currency.setdefault(code, []).append(territory)

    rows = []
    for code in sorted((dataset_codes & active) - EXCLUDED):
        if code not in fa or code not in en:
            sys.exit(f"missing CLDR name for {code}")
        rows.append({
            "code": code,
            "nameFa": fa[code],
            "nameEn": en[code],
            "symbol": code,
            "flag": flag_for(code, territories_by_currency),
        })

    with open(args.out, "w", encoding="utf-8") as fh:
        json.dump(rows, fh, ensure_ascii=False, indent=1)
        fh.write("\n")
    print(f"wrote {len(rows)} currencies to {args.out}")


if __name__ == "__main__":
    main()
