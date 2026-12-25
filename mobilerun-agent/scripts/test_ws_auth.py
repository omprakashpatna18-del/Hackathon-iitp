"""Unit checks for the WebSocket bearer-auth compatibility path."""

import unittest

from src.api.websocket_auth import is_websocket_authorized


class WebSocketAuthTests(unittest.TestCase):
    def test_bearer_header_is_accepted(self) -> None:
        self.assertTrue(
            is_websocket_authorized(
                "unit-test-token",
                "Bearer unit-test-token",
                None,
            ),
        )

    def test_legacy_query_token_remains_accepted(self) -> None:
        self.assertTrue(is_websocket_authorized("unit-test-token", None, "unit-test-token"))

    def test_missing_or_invalid_credentials_are_rejected(self) -> None:
        self.assertFalse(is_websocket_authorized("unit-test-token", None, None))
        self.assertFalse(
            is_websocket_authorized(
                "unit-test-token",
                "Bearer wrong-token",
                None,
            ),
        )

    def test_authentication_is_optional_when_no_token_is_configured(self) -> None:
        self.assertTrue(is_websocket_authorized("", None, None))


if __name__ == "__main__":
    unittest.main()
