import json
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]


class ContractFixturesTest(unittest.TestCase):
    def test_lifetime_contract_distinguishes_entitlement_from_refresh(self):
        schema = json.loads((ROOT / "license-claims.schema.json").read_text(encoding="utf-8"))
        self.assertEqual(schema["if"]["properties"]["plan"]["const"], "lifetime")
        self.assertEqual(schema["then"]["properties"]["expiresAt"], {"type": "null"})
        self.assertEqual(schema["then"]["properties"]["status"], {"const": "active"})
        self.assertEqual(schema["else"]["properties"]["expiresAt"]["type"], "string")

    def test_license_contract_rejects_undeclared_fields_by_design(self):
        schema = json.loads((ROOT / "license-claims.schema.json").read_text(encoding="utf-8"))
        self.assertFalse(schema["additionalProperties"])
        self.assertEqual(set(schema["required"]), set(schema["properties"]))
        self.assertEqual(schema["properties"]["version"]["const"], 1)


if __name__ == "__main__":
    unittest.main()
