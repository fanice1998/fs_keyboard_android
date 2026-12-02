# Lexicon Updates

This directory holds automatically generated candidate word lists for the offline Zhuyin dictionary.

## How it works

- `.github/workflows/update-lexicon.yml` runs daily (Taiwan midnight) via GitHub Actions.
- `scripts/update_lexicon.py` scrapes PTT board titles, extracts CJK tokens, filters against the existing RIME dictionary, and writes a JSON file here.
- The workflow commits the result back to the repository.

## Files

- `candidates/YYYY-MM-DD.json` — daily snapshot
- `candidates/latest.json` — always points to the most recent run

## Next steps

1. Improve segmentation (replace the simple CJK-run extractor with `jieba` or CKIP).
2. Add more sources (Dcard, YouTube titles, etc.).
3. Build a review / merge step that turns approved candidates into RIME dictionary entries (`word\tzhuyin\tfreq`).
4. Have the Android app periodically download `latest.json` (or a signed release asset) and merge new words into the local lexicon.

## Notes

- The scraper is intentionally conservative (rate-limited, only titles).
- Review candidates before promoting them into the core dictionary.
- No user typing data is ever uploaded.
