"""Fit connected slope seams across the Svalka terrain polygon.

Dry-run by default. Use --repair-from with the applied infill journal to
repair existing generated slopes. Use --apply to publish a verified plan.
"""

from raid_infill import main


if __name__ == "__main__":
    main("svalka")
