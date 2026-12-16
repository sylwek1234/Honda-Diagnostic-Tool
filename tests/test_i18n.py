"""i18n module tests (PL/EN switching, persistence, formatting).

SPDX-License-Identifier: GPL-3.0-or-later
"""

from honda_vfr800f_diagnostic import i18n


def teardown_function():
    i18n.set_language(i18n.DEFAULT_LANGUAGE)


def test_tr_pl_en():
    i18n.set_language("pl")
    assert i18n.tr("conn.connect") == "Połącz"
    i18n.set_language("en")
    assert i18n.tr("conn.connect") == "Connect"


def test_tr_unknown_key_returns_key():
    assert i18n.tr("no.such.key") == "no.such.key"
    assert i18n.tr("no.such.key", a=1) == "no.such.key"


def test_tr_format_kwargs():
    i18n.set_language("en")
    assert i18n.tr("hist.samples", n=3) == "samples: 3"
    i18n.set_language("pl")
    assert i18n.tr("hist.samples", n=3) == "próbek: 3"


def test_set_language_rejects_unknown():
    assert not i18n.set_language("de")
    assert i18n.get_language() in i18n.SUPPORTED


def test_every_string_has_all_languages():
    for key, entry in i18n.STRINGS.items():
        for lang in i18n.SUPPORTED:
            assert lang in entry, f"i18n key {key!r} misses language {lang!r}"
            assert entry[lang].strip(), f"i18n key {key!r}[{lang}] is empty"


def test_language_persistence(tmp_path):
    cfg = tmp_path / "config.json"
    assert i18n.load_saved_language(cfg) in i18n.SUPPORTED  # no file -> fallback
    i18n.save_language("en", cfg)
    assert i18n.load_saved_language(cfg) == "en"
    i18n.save_language("pl", cfg)
    assert i18n.load_saved_language(cfg) == "pl"


def test_language_persistence_survives_broken_file(tmp_path):
    cfg = tmp_path / "config.json"
    cfg.write_text("{not json", encoding="utf-8")
    assert i18n.load_saved_language(cfg) in i18n.SUPPORTED


def test_describe_language(tmp_path):
    from honda_vfr800f_diagnostic.core.dtc_db import describe
    i18n.set_language("pl")
    assert describe(1).startswith("1 (Czujnik MAP")
    i18n.set_language("en")
    assert describe(1).startswith("1 (MAP sensor")
    assert describe(1, lang="pl").startswith("1 (Czujnik MAP")
