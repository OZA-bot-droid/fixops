import pytest
from pydantic import ValidationError

from app.schemas.auth import VerifiedUserContext


def test_personal_keeps_existing_scope():
    user = VerifiedUserContext(member_id=1, organization_id=2, role="USER")
    assert user.occupancy_scope() == {}


def test_household_scope_is_bound_to_positive_occupancy():
    user = VerifiedUserContext(member_id=1, organization_id=2, role="USER",
                               account_type="HOUSEHOLD", occupancy_version=2)
    assert user.occupancy_scope() == {"occupancy_version": 2}


@pytest.mark.parametrize("role,version", [("USER", 0), ("ADMIN", 1), ("USER", True)])
def test_invalid_household_context(role, version):
    with pytest.raises(ValidationError):
        VerifiedUserContext(member_id=1, organization_id=2, role=role,
                            account_type="HOUSEHOLD", occupancy_version=version)
