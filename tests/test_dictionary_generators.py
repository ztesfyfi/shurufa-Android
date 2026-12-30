import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))

import gen_pinyin
import gen_wubi
import gen_stroke
import gen_u_mode


class DictionaryGeneratorTests(unittest.TestCase):
    def test_pinyin_generator_keeps_cjk_extension_a(self):
        self.assertTrue(gen_pinyin.ok_word("㐀"))
        self.assertTrue(gen_pinyin.ok_word("龘"))
        self.assertTrue(gen_pinyin.ok_word("𠀀"))
        self.assertTrue(gen_pinyin.ok_word("𬻿"))
        self.assertFalse(gen_pinyin.ok_word("🙂"))

    def test_wubi_generator_keeps_cjk_extension_a(self):
        self.assertTrue(gen_wubi.keep_char("㐀"))
        self.assertTrue(gen_wubi.keep_char("龘"))
        self.assertTrue(gen_wubi.keep_char("𠀀"))
        self.assertTrue(gen_wubi.keep_char("𬻿"))
        self.assertFalse(gen_wubi.keep_char("🙂"))

    def test_stroke_generator_keeps_cjk_extension_a(self):
        self.assertTrue(gen_stroke.cjk_ideograph("㐀"))
        self.assertTrue(gen_stroke.cjk_ideograph("龘"))
        self.assertTrue(gen_stroke.cjk_ideograph("𠀀"))
        self.assertTrue(gen_stroke.cjk_ideograph("𬻿"))
        self.assertTrue(gen_stroke.cjk_ideograph("龘"))
        self.assertFalse(gen_stroke.cjk_ideograph("🙂"))

    def test_u_mode_extracts_ids_components(self):
        self.assertEqual(["亻", "人"], gen_u_mode.extract_leaves("⿰亻人"))
        self.assertEqual(["木", "木", "木"], gen_u_mode.extract_leaves("⿱⿰木木木"))
        self.assertEqual("⿰亻人", gen_u_mode.clean_ids("^⿰亻人$(GHTJKPV)"))

    def test_u_mode_supports_supplementary_cjk(self):
        self.assertTrue(gen_u_mode.is_cjk("𠀀"))
        self.assertTrue(gen_u_mode.is_cjk("𬻿"))
        self.assertTrue(gen_u_mode.is_cjk("龘"))
        self.assertFalse(gen_u_mode.is_cjk("🙂"))


if __name__ == "__main__":
    unittest.main()
