<!--
Thank you for contributing to Shurufa / MyIME.
Please fill in the sections below so the change can be reviewed efficiently.
-->

## Summary

<!-- One or two sentences: what does this change do? -->

## Motivation

<!-- Link the issue, or describe the user-visible problem and expected behavior. -->

## Type of change

- [ ] Bug fix (input correctness, candidate quality, lifecycle stability)
- [ ] Input feel / UI change (keyboard, candidates, settings)
- [ ] Feature (dictionaries, sync, auxiliary tools)
- [ ] Build / CI / infrastructure
- [ ] Documentation

## Input-path impact

<!-- Does this touch the primary typing path (candidate ranking, space/enter/
backspace semantics, dictionary load)? If yes, describe how the first-candidate
hit rate and typing feel are preserved or improved. -->

## Testing

- [ ] `gradle testDebugUnitTest` passes locally
- [ ] Debug build succeeds (`gradle assembleDebug`)
- [ ] Manual IME testing in at least one real text field, covering the affected input mode(s)

## Checklist

- [ ] No private user dictionaries, tokens, or keystores are committed
- [ ] New third-party assets (if any) are listed in docs/THIRD_PARTY_NOTICES.md
- [ ] Documentation / CHANGELOG updated when user-visible behavior changes
