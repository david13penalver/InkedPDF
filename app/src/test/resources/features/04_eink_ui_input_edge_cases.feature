Feature: Kaleido 3 E-ink UI and conflict-free input arbitration edge cases (Spec 04)

  Scenario: Highlighting with stylus or finger never triggers accidental page turn
    Given a reader input arbiter in HIGHLIGHT mode with finger drawing false
    When a TOUCH pointer drags from 100, 200 to 260, 220 and releases
    Then the release outcome is CommitHighlight
    When a STYLUS pointer drags from 100, 300 to 260, 320 and releases
    Then the release outcome is CommitHighlight

  Scenario: Draw mode enforces stylus-only palm rejection unless finger drawing is enabled
    Given a reader input arbiter in DRAW mode with finger drawing false
    When a TOUCH pointer presses down on an unzoomed page
    Then the pointer action is IGNORED
    When a STYLUS pointer drags from 50, 50 to 120, 80 and releases
    Then the release outcome is CommitInk

  Scenario: Multi-pointer pinch within 40 ms slop cancels accidental single-pointer highlight
    Given a reader input arbiter in HIGHLIGHT mode with finger drawing false
    When a TOUCH pointer presses down at timestamp 1000 ms
    And a second pointer arrives at timestamp 1025 ms
    Then the pending single-pointer stroke is cancelled
    And releasing the pointer produces None

  Scenario: Hardware pagination keys turn pages in every tool mode unless disabled
    When hardware key VOLUME_DOWN is pressed with hardware pagination enabled
    Then the hardware key action is NEXT_PAGE
    When hardware key VOLUME_UP is pressed with hardware pagination enabled
    Then the hardware key action is PREV_PAGE
    When hardware key VOLUME_DOWN is pressed with hardware pagination disabled
    Then the hardware key action is NONE
