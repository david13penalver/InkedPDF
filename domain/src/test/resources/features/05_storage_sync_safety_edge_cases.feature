Feature: Local storage and third-party Drive sync safety edge cases (Spec 05)

  Scenario: Incremental save failure falls back to full save and commits cleanly
    Given a synced PDF file on disk with original bytes "PDF_V1"
    And a PDF engine where incremental save fails but full save succeeds with valid integrity
    When I save annotations to the document without conflict resolution
    Then the save commit succeeds
    And full save fallback was invoked
    And the synced file on disk now contains "PDF_ANNOTATED"

  Scenario: Corrupt staged PDF fails integrity verification and never touches the synced file
    Given a synced PDF file on disk with original bytes "PDF_V1"
    And a PDF engine that produces a corrupt staged file failing integrity check
    When I save annotations to the document without conflict resolution
    Then the save commit fails with an integrity error
    And the synced file on disk still contains "PDF_V1"

  Scenario: External Drive sync modification triggers conflict detection and SAVE_AS_COPY preserves both
    Given a synced PDF file on disk with original bytes "PDF_V1"
    And an open reading session captured before an external sync updated the file to "PDF_REMOTE_V2"
    When I save annotations to the document without conflict resolution
    Then a sync conflict is detected
    And the synced file on disk still contains "PDF_REMOTE_V2"
    When I re-save annotations resolving the conflict with SAVE_AS_COPY
    Then the save commit succeeds as a new annotated copy
    And the synced file on disk still contains "PDF_REMOTE_V2"
