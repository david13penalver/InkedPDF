Feature: Scientific PDF layout analysis, auto-crop, and ink simplification edge cases (Spec 03)

  Scenario: Dragging vertically inside Column 1 never bleeds into Column 2
    Given a two-column scientific page with 10 left lines and 10 right lines
    When I drag-select from PDF point 70.0, 145.0 to 250.0, 280.0
    Then the extracted highlight text contains "Left column line 0"
    And the extracted highlight text does not contain "Right column"

  Scenario: Dragging across a full-width spanning table follows left-to-right row order
    Given a two-column page containing a 4-column spanning table with two rows
    When I drag-select across row 1 of the spanning table from left cell to right cell
    Then the extracted highlight text contains "Model A", "94.2%", "12 ms", and "Best"
    And the extracted highlight text does not contain "Model B"

  Scenario: Auto-crop on a sparse title page falls back safely and toggling OFF restores full bounds
    Given an auto-crop calculator with 12.0 pt padding
    When page 0 has detected content bounds 72.0, 72.0, 540.0, 720.0 on a 612.0 x 792.0 page with auto-crop true
    And page 2 has sparse content bounds 200.0, 200.0, 320.0, 260.0 with auto-crop true
    Then page 2 crop box falls back to left 60.0 and right 552.0
    When page 2 is computed with auto-crop false
    Then page 2 crop box matches full page 0.0, 0.0, 612.0, 792.0

  Scenario: Simplifying a dense freehand arrow stroke reduces points while preserving the arrowhead tip
    Given a dense freehand arrow stroke of 53 points with tip at 100.0, 0.0
    When I simplify the stroke with epsilon 0.35 pt
    Then the simplified stroke has at most 4 points
    And the simplified stroke preserves the point 100.0, 0.0
