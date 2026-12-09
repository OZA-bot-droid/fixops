"""FixOps MCP Streamable HTTP technical spike.

Ping, three Inventory, two Asset and three WorkOrder and one booking read-only tool are registered.
Domain tools require service authentication, delegated user identity, and
independent downstream authorization. Other adapters remain unregistered.
"""
import os

from mcp.server.mcpserver import MCPServer
from mcp.server.transport_security import TransportSecuritySettings
from app.tools.dev import register_dev_tools
from app.tools.inventory import register as register_inventory_tools
from app.tools.asset import register as register_asset_tools
from app.tools.workorder import register as register_workorder_tools
from app.tools.booking import register as register_booking_tools

mcp = MCPServer("FixOps MCP Server")
register_dev_tools(mcp)
register_inventory_tools(mcp)
register_asset_tools(mcp)
register_workorder_tools(mcp)
register_booking_tools(mcp)

def main() -> None:
    # Limit access at the Compose/Docker network boundary as well.
    # Host-header / DNS-rebinding settings must be validated with pinned SDK.
    mcp.run(
        transport="streamable-http",
        host=os.getenv("MCP_BIND_HOST", "0.0.0.0"),
        port=int(os.getenv("MCP_PORT", "8090")),
        stateless_http=True,
        json_response=True,
        transport_security=TransportSecuritySettings(
            enable_dns_rebinding_protection=True,
            allowed_hosts=["mcp", "mcp:*", "localhost", "localhost:*", "127.0.0.1:*"],
            allowed_origins=[],
        ),
    )


if __name__ == "__main__":
    main()
