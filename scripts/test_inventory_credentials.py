import unittest
from pathlib import Path
from inventory_credentials import RECIPIENTS, MANAGED, validate, scoped_environment, compose_mapping_errors

class CredentialTest(unittest.TestCase):
    def setUp(self):
        self.values = {key: chr(65+i)*43 for i,key in enumerate(MANAGED)}
    def test_missing_short_placeholder_and_duplicates(self):
        self.assertEqual(validate(self.values), [])
        for value in ("", "short", "REPLACE_"+"x"*48, "x"*43+"\n"):
            values = {**self.values, "INVENTORY_AUTHZ_KEY": value}
            self.assertTrue(validate(values))
        values = {**self.values, "INVENTORY_AUTHZ_KEY": self.values["WORKORDER_AUTHZ_KEY"]}
        errors = validate(values)
        self.assertTrue(errors)
        self.assertNotIn(values["INVENTORY_AUTHZ_KEY"], " ".join(errors))
    def test_grpc_key_required_only_when_enabled(self):
        values = {**self.values, "WORKORDER_GRPC_SERVICE_KEY": ""}
        self.assertEqual(validate(values), [])
        self.assertTrue(validate({**values, "WORKORDER_GRPC_ENABLED": "true"}))
        self.assertTrue(validate({**self.values, "WORKORDER_GRPC_SERVICE_KEY": self.values["WORKORDER_AUTHZ_KEY"]}))
    def test_booking_enablement_requires_all_flags_and_distinct_keys(self):
        enabled={**self.values,"MCP_TOOLS_ENABLED":"true","BOOKING_TOOLS_ENABLED":"true","WORKORDER_GRPC_ENABLED":"true"}
        self.assertEqual(validate(enabled),[])
        for flag in ("MCP_TOOLS_ENABLED","WORKORDER_GRPC_ENABLED"):
            self.assertTrue(validate({**enabled,flag:"false"}))
        for key in ("MCP_SERVICE_KEY","AI_WORKORDER_READ_KEY","WORKORDER_GRPC_SERVICE_KEY","WORKORDER_GRPC_CONFIRMATION_KEY"):
            self.assertTrue(validate({**enabled,key:""}),f"{key} must be required when booking is enabled")
        self.assertTrue(validate({**enabled,"MCP_SERVICE_KEY":enabled["WORKORDER_GRPC_SERVICE_KEY"]}))
    def test_scoped_environment_removes_inherited_keys(self):
        parent = {**{k:"inherited" for k in MANAGED}, "PATH":"fixture"}
        for service in ("member","workorder","inventory","asset","ai","mcp","gateway","frontend"):
            env = scoped_environment(parent,service,self.values)
            self.assertEqual(env["PATH"],"fixture")
            for key, recipients in MANAGED.items():
                if service in recipients:
                    self.assertEqual(env[key],self.values[key])
                else:
                    self.assertNotIn(key,env)
    def test_compose_exact_recipients(self):
#         source = (Path(__file__).resolve().parents[1]/"compose.yml").read_text()
        source = (Path(__file__).resolve().parents[1]/"compose.yml").read_text(encoding="utf-8")
        self.assertEqual(compose_mapping_errors(source),[])
        self.assertTrue(compose_mapping_errors(source.replace("INVENTORY_AUTHZ_KEY:", "WRONG_KEY:",1)))
        self.assertTrue(compose_mapping_errors(source.replace("  gateway:\n", "  gateway:\n    environment:\n      INVENTORY_AUTHZ_KEY: ${INVENTORY_AUTHZ_KEY}\n",1)))
if __name__ == "__main__":
    unittest.main()
