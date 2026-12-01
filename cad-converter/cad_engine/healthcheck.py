"""Readiness probe for the Linux CAD converter image."""

import json
import sys
from urllib.request import urlopen


def main():
    try:
        with urlopen("http://127.0.0.1:8090/health", timeout=3) as response:
            health = json.load(response)
        expected = {"status": "ok", "schemaVersion": "2.0", "engineVersion": "2.0.0",
                    "maxConcurrentJobs": 1, "compute": "CPU"}
        if any(health.get(k) != v for k, v in expected.items()) or not {"ASCII_DXF", "BINARY_DXF", "DWG"}.issubset(
            health.get("sourceFormats", ())
        ):
            raise ValueError("CAD V2 version or capabilities do not match the image contract")
    except (OSError, ValueError, AttributeError, TypeError) as error:
        sys.exit(str(error))


if __name__ == "__main__":
    main()
