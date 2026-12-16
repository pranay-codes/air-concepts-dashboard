# UC4 Money Out display

Human request, 16 December 2026: show Total Money Out as a negative amount, with red as a visual cue, and ensure calculations remain correct.

Display the cash-flow sign on the forecast total only; leave the server expense values and calculation unchanged. Zero remains 0.00 and unavailable values remain unavailable. Closing balance remains opening plus Money In minus Money Out. A negative expense total displays as a positive contribution.

Plan: update ForecastGrid.tsx and its component test; verify the existing balance calculation tests and the frontend checks. Done when the sign, zero, unavailable values and closing calculations are correct, and remaining verification gaps are reported.
