def is_websocket_authorized(
    expected_token: str,
    authorization_header: str | None,
    query_token: str | None,
) -> bool:
    if not expected_token:
        return True
    return (
        authorization_header == f"Bearer {expected_token}"
        or query_token == expected_token
    )
