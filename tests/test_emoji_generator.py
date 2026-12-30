import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts"))
import gen_emoji


class EmojiGeneratorTests(unittest.TestCase):
    def test_people_body_subgroups_are_split(self):
        source = """# group: People & Body
# subgroup: hand-fingers-open
1F44B ; fully-qualified # 👋 waving hand
# subgroup: person
1F9D1 ; fully-qualified # 🧑 person
# subgroup: person-gesture
1F937 ; fully-qualified # 🤷 person shrugging
# subgroup: person-role
1F9D1 200D 2695 FE0F ; fully-qualified # 🧑‍⚕️ health worker
# subgroup: body-parts
1F9B7 ; fully-qualified # 🦷 tooth
# subgroup: family
1F46A ; fully-qualified # 👪 family
"""
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "emoji-test.txt"
            path.write_text(source, encoding="utf-8")
            cats = gen_emoji.parse(path)
        self.assertIn("👋", cats["手势"])
        self.assertIn("🧑", cats["人物"])
        self.assertIn("🤷", cats["人物动作"])
        self.assertIn("🧑‍⚕️", cats["职业"])
        self.assertIn("🦷", cats["身体"])
        self.assertIn("👪", cats["家庭"])
        self.assertNotIn("👋", cats["人物"])


if __name__ == "__main__":
    unittest.main()
