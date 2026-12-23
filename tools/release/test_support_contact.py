"""The release workflow must not ship an app whose report button writes to nobody."""

import tempfile
import unittest
from pathlib import Path

from verify_support_contact import support_email

ROOT = Path(__file__).parents[2]


class SupportContactTest(unittest.TestCase):
    def read(self, text: str) -> str:
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "support.properties"
            path.write_text(text)
            return support_email(path)

    def test_reads_the_address_and_ignores_comments(self) -> None:
        self.assertEqual(self.read("# supportEmail=no\nsupportEmail = help@example.com\n"), "help@example.com")
        self.assertEqual(self.read("supportEmail=\n"), "")

    def test_the_release_workflow_checks_it_before_signing(self) -> None:
        workflow = (ROOT / ".github" / "workflows" / "release.yml").read_text()
        check = workflow.index("python3 tools/release/verify_support_contact.py")
        self.assertLess(check, workflow.index("\n  sign:"))


if __name__ == "__main__":
    unittest.main()
