
def validate_positive_ids(
    *values: int,
    message: str = "Invalid ID",
) -> None:
    """ID가 양의 정수인지 검증한다."""

    if any(
        isinstance(value, bool)
        or not isinstance(value, int)
        or value <= 0
        for value in values
    ):
        raise ValueError(message)


def validate_complex_id(
    complex_id: int | None,
) -> None:
    """단지 ID는 None 또는 양의 정수만 허용한다."""

    if complex_id is not None:
        validate_positive_ids(
            complex_id,
            message="Invalid complex scope",
        )
