Feature: Screen rotation stability and configuration-change preservation (Spec 08)

  Scenario: Rotating from portrait to landscape preserves open page, annotations, and dirty state
    Given an open reader session on page index 2 of a 5-page paper in portrait 1860 by 2480
    And an unsaved ink annotation and an active ink preview stroke
    When the viewport rotates to landscape 2480 by 1860
    Then the active page index remains 2
    And the ink annotation count on the page remains 1
    And unsaved changes and undo availability remain true
    And the transient ink preview is cleared
    And the viewport transform width is 2480 and height is 1860

  Scenario: Re-receiving the same document reference after configuration change does not reset session
    Given an open reader session on page index 2 of a 5-page paper in portrait 1860 by 2480
    And an unsaved ink annotation and an active ink preview stroke
    When the same document reference is passed to open without forceReload
    Then the active page index remains 2
    And the ink annotation count on the page remains 1
    And unsaved changes and undo availability remain true
