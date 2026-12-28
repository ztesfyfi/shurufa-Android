import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

import gen_pinyin
import gen_wubi
import gen_stroke


class DictionaryGeneratorTests(unittest.TestCase):
    def test_pinyin_generator_keeps_cjk_extension_a(self):
        self.assertTrue(gen_pinyin.ok_word("㐀"))
        self.assertTrue(gen_pinyin.ok_word("龘"))
        self.assertFalse(gen_pinyin.ok_word("🙂"))

    def test_wubi_generator_keeps_cjk_extension_a(self):
        self.assertTrue(gen_wubi.keep_char("㐀"))
        self.assertTrue(gen_wubi.keep_char("龘"))
        self.assertFalse(gen_wubi.keep_char("🙂"))

    def test_stroke_generator_keeps_cjk_extension_a(self):
        self.assertTrue(gen_stroke.cjk_bmp("㐀"))
        self.assertTrue(gen_stroke.cjk_bmp("龘"))
        self.assertFalse(gen_stroke.cjk_bmp("🙂"))


if __name__ == "__main__":
    unittest.main()
