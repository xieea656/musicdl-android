"""Test bootstrap: expose the on-device Python sources to pytest.

The Python code that ships in the APK lives in app/src/main/python; the same
code is imported here so CI can unit-test it on a normal CPython (3.12).
"""

import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PY_SRC = ROOT / "app" / "src" / "main" / "python"

if str(PY_SRC) not in sys.path:
    sys.path.insert(0, str(PY_SRC))
