# Changelog

## 1.87

- Do not print a stack trace when the unit does not answer a poll. An `IOException`, for example `Receive timed out`, gives only the line `Error polling data: <message>`. On the station, these stack traces were 2,160 of the journal lines on 2026-12-14. Other exceptions still print their stack trace.

## 1.86

- Add `GET /api/fan/commands?after=<id>`. It returns the fan speeds that automatic control wrote. Each command has the time, the observed speed before the write, the new speed, the reason and the result. Husets stemme reads it every minute and puts the commands in its event log. A speed that an API request writes is not in the list. If the poll writes that speed again because the unit did not hold it, that write is also not in the list.
- The id of a command is its time in epoch milliseconds, or the highest id plus 1 if that is larger. Ids only go up, also after a restart or after a restore of the database from a backup, unless the clock goes back. One answer has at most 500 commands. An `after` that is not a whole number gives 400.
- The poll writes the commands to the new `fan_commands` table after it releases the lock on the unit. While the database is not available, up to 200 commands wait in memory. A fault in this log does not stop or delay a fan write. Fan control does not change. The service keeps the commands for 400 days.

## 1.85

- Average the heat-loss guard's moisture input over the last three minutes. The guard needs at least three valid polls, so one whole-number humidity change cannot decide a probe by itself. One failed poll does not restart the average, but a gap longer than three minutes does. These checks do not change the humidity or mould safety limits.
- Use mixing ratio to choose between full shower boost and gentle recovery when the pre-rise moisture baseline and extract temperature are available. This avoids a temperature change alone keeping full boost active. Restored boosts without a moisture baseline use the existing relative-humidity fallback.
- The guard does not check `normal_speed` again after a successful probe. A replay of the logged polls showed that such a check adds 113, 117 and 188 minutes at speed 2 or higher in three of the five showers. No fault was seen in those showers. In one shower, humidity stayed about 3 points above the level before the shower for 90 minutes. The guard must save heat in this case.
- These changes have not been tested with independent bathroom measurements. A replay uses moisture from the old fan speeds and cannot show the physical drying effect.

## 1.84

- Keep the heat-loss guard's hold for at least one probe window (`heat_loss_probe_minutes`). After a stalled probe, the guard gives one speed back and holds it. Before, one sensor count of drying released the hold, but the given-back speed caused that drying. On 4 and 8 November, all four holds ended after 60-169 s, and two of the three probes that followed stalled again. As a result, the fan went back to speed 1 too early after a shower. Now the hold ends only after a full window, and only when the mixing ratio is `heat_loss_progress_g_per_kg` below the level at the stall. A new moisture event and the other release conditions of the guard still end the hold immediately. No settings change.
- Cost: in cold weather the fan can stay longer at speed 2. A replay of the logged polls from 2 to 8 November shows the cost. The target was speed 2 or higher for 6 more minutes on 4 November and for 41 more minutes on 8 November. The replay uses humidity that was measured at the lower speed, so it cannot show faster drying at speed 2. The existing check for a stalled humidity recovery still applies: if 30 minutes at speed 2 or higher give less than 0.3 g/kg of drying, the recovery stops. The effect on drying time is not measured yet.
- Change the log line for the end of a hold to "hold released after a full window, moisture fell at the speed it gave back". The old line said that moisture fell "unaided", which was not true.

## 1.83

- Run outside Home Assistant. A hosting profile (`GENVEX_HOSTING=addon|native|local`, auto-detected from `SUPERVISOR_TOKEN`) selects the database path, web bind address and port, and whether Home Assistant sensors are published. With no new settings the add-on behaves as in 1.82. Native hosting binds `127.0.0.1`, reads `GENVEX_DB_PATH` or `STATE_DIRECTORY`, and exits with code 1 when the web server cannot bind or the database cannot start, instead of running on without them. The profile is logged once at startup. See `native/genvex.env.example` and the README.
- Add `GET`/`HEAD /healthz`: 200 while the web server, database and poll loop work, 503 otherwise or while shutting down, independent of whether the unit answers (`device` reports `ok`, `stale`, `failed` or `awaiting`; `?require=device` also requires `ok`). The web server now has a pool of four threads, so a request waiting for a device poll no longer blocks the others. An exception in one poll no longer silently ends polling.
- Shut down cleanly on `SIGTERM`: health turns 503, intake stops, a running maintenance restart is allowed to finish on speed 1, and the control state is saved. Nothing new is written to the unit.
- Compute sunset locally from `GENVEX_LATITUDE`/`GENVEX_LONGITUDE` when Home Assistant's `sun.sun` is unavailable, instead of the fixed 18:00 window, which started evening cooling hours before sunset in summer. `sun.sun` still takes precedence in the add-on.
- Serve only the dashboard page (`/` and `/index.html`) instead of every file on the classpath, which exposed class files, `pom.xml` and the SQLite library. Add an optional `GENVEX_ALLOWED_HOSTS` check of the `Host` and `Origin` headers, off by default. Pin Chart.js to 4.6.1.
- Add a test that keeps the option defaults in `config.json`, `run.sh`, `HumidityMonitor` and the native env example identical.
- Shutdown: a fan or restart request that was already waiting behind a poll is refused (503) once SIGTERM has arrived, a poll that was queued behind such a request no longer reconnects and writes the fan, and the web server stays up until the end so `/healthz` really answers 503 during shutdown. `/healthz?require=device` works with other query parameters, and a wall clock stepped backwards no longer hides a dead poll loop.
- Request bodies over 8 KB are refused with 413 (a 48 MB body used to kill the JVM with an out-of-memory error), and the system-mode request body is no longer written to the log, where a newline could forge log lines. The `until` in the manual boost answer is read under the lock that wrote it.
- `/api/history` is streamed instead of built in memory: a month where the controller changed its mind on every sample (about 33 MB) used to need more than the 128 MB heap. The JSON is byte-identical.
- Native and local profiles only (the add-on is unchanged): `Origin` must match `Host` for a `POST` and cross-site requests are refused, a non-loopback `GENVEX_WEB_BIND` is refused in `native`, `GENVEX_DB_PATH` may not contain `?`, slow requests are cut after 10 s (headers) and 60 s (response), the page is sent with anti-framing headers, and the page and `/api/history` are gzipped for clients that ask (about 17-22 times smaller).
- The dashboard stops its 30-second refresh while the tab is hidden and refreshes once when it is shown again.
- `databaseStartFailed` is cleared by the first successful write, so `/healthz` recovers after a transient start-up error.

## 1.82

- Keep 13 months of history instead of one month (about 1.1 million rows per year at the default 30-second poll), so a full heating season can be analysed. Rows already removed by earlier versions cannot be recovered. Fan control is unchanged.
- Add `GenvexProbe`, a read-only diagnostic that dumps datapoints and setpoints 0-127 with the unit's setpoint-read command and labels them with the genvexnabto Optima 270 addresses for comparison. An optional watch mode samples supply duty, setpoint 7 and datapoint 24 over time. The probe never writes to the unit.

## 1.81

- Add a countdown and stop button for temporary manual boost. Stopping requests a fresh automatic evaluation without forcing a fan speed or resetting humidity recovery and protection state; monitor-only mode remains respected. An accepted stop does not imply a confirmed physical speed change.
- Break chart lines across missing measurements. Preserve both sides of each real gap when downsampling week/month history, without treating normal downsampling as an outage.
- Zoom around recorded control events by clicking a triangle marker or recent-event entry. Retain the selected view and keep zoom controls keyboard accessible.
- Remember history range, view and series selections in the browser. Do not persist control commands or absolute zoom windows; unavailable browser storage does not interrupt the dashboard.
- Add a rolling 24-hour overview of observed time at stages 0-4 and automatic target increases. Missing intervals and the unobserved tail remain explicitly unknown; statistics are independent of the selected graph range and exclude manual changes from automatic increase counts.
- Extend backend and dashboard regression coverage for stopping boost, gap boundaries, summary accounting, preferences, event navigation and independent request failures. Fan-control thresholds are unchanged.

## 1.80

- Explain the current control decision on the dashboard, distinguishing gentle recovery, strong boost, cooling, manual control and heat-loss limiting. Show the observed fan stage separately from the policy request, limited target and last commanded stage.
- Record decision reasons and targets with each new history sample. Mark control changes on the graph and list recent events; preserve short events when downsampling week/month history. Older samples keep unknown reasons rather than inferring an explanation.
- Default to humidity and fan-stage history, with separate temperature and custom views. Add 3/6/12-hour ranges, keyboard-accessible tabs and native time-window/slider zoom that survives automatic refreshes.
- Display moisture in g/kg, its signed change over 30 minutes and the recovery baselines. Trend data requires continuous valid observations and becomes unavailable after gaps, missing temperatures or failed polls.
- Base connection freshness on the last successful device poll, not the browser request. Distinguish stale device data, failed polls, unreachable API and unavailable history; hide startup sentinel measurements. A failed history request keeps already-loaded data clearly labelled.
- Migrate existing databases in place and restrict history queries to the selected range plus its preceding sample. Add backend and dependency-free dashboard regression tests; fan-control thresholds are unchanged.

## 1.79

- Handle modest rapid humidity rises with speed 2 instead of immediately demanding full shower boost. Reserve the configured boost speed for a rise above the frozen baseline of at least 8 percentage points or twice `humidity_rise_threshold`, whichever is greater. Existing very-high-humidity protection, configured normal speed and evening cooling still take precedence.
- Step back to gentle recovery as the excess humidity falls, with the configured deadband preventing speed chatter. With defaults, full boost starts at an 8-point rise, drops below 5 points, and cannot restart until the rise reaches 8 points again. The heat-loss guard can reduce this target but cannot turn a modest event back into speed 3.
- Count observed gentle-recovery airflow toward the 30-minute stalled-drying check, while retaining interruption, manual-control and defrost protections. Log these events as humidity recovery rather than assuming every small rise is a shower.
- Add regression tests for the small evening rises, strong shower escalation, recovery hysteresis, continued drying at speed 2, stalled gentle recovery and cold-weather guard interactions.

## 1.78

- Release a shower boost that makes no measurable drying progress over 30 minutes at the observed boost speed, including boosts restored with an obsolete pre-shower baseline. Require a fall of at least 0.3 g/kg, or 2 humidity percentage points when extract temperature is unavailable. Ordinary high-humidity protection remains active after release.
- Keep boost while the air is still drying, and start a fresh progress window for a new rapid humidity rise. Manual control, monitor/static mode, defrost, reduced fan speed, missing readings and changes of measurement basis cannot count as a completed progress window. Restarting begins a new observation window without discarding the persisted recovery baseline.
- Treat a fan setpoint read-back of zero as unavailable while the fan is running. Use the duty-derived speed for startup and command feedback in that case, preventing repeated writes and false rejection warnings when the unit already runs at the requested speed. Real speed mismatches still use paced retries.
- Add regression coverage for restored boosts during slow weather drift, continuing drying, stalled recovery, new showers, interrupted observation windows and zero-readback feedback.

## 1.77

- Require the configured humidity rise (4 percentage points by default) within 5 minutes as well as above the rolling baseline before starting shower boost. Slow weather-related humidity drift no longer qualifies just because it accumulates above that baseline; ordinary high-humidity protection is unchanged.
- Discard rapid-rise evidence after missing readings, paused boost detection or recovery, so stale readings cannot start or immediately retrigger a shower boost.
- Preserve fan retry backoff when the unit briefly accepts a setpoint before reverting it. Reset the counter only after the setpoint remains stable for the maximum retry interval (30 minutes by default); interrupted polling and paused control do not count as stable feedback.
- Add regression coverage for slow humidity drift, rapid showers, observation gaps, recovery rearming and transient setpoint acceptance.
- Support `./publish.sh --build-only` to test and package locally without staging, committing or pushing changes.

## 1.76

- Recognise a second, smaller shower. The heat-loss guard compared moisture against the highest reading it had ever seen, so once one shower had set that mark, a later shower staying below it was invisible: on a damp evening the fan could sit at normal speed through an entire second shower. A rise of roughly two humidity points above the level last measured now counts as a new event and hands the full speed straight back.
- Report the guard's own state honestly in the log. A new moisture event was announced as "moisture is falling unaided again" on the same line as a reading that had just risen, and the two states printed as `off` — watching without limiting the fan, and holding after a stall — are now named, so the log no longer says the guard has let go while it is still blocking the next step-down.
- Build releases against Java 17 itself instead of against whichever JDK happens to be installed. The pinned build JDK had gone missing, so published jars were compiled against a much newer class library while still claiming to target 17, which could fail at runtime on the add-on's Java 17 base image.
- Correct the add-on documentation: the guard's peak protection expires once the peak is older than one probe window, and a shower boost that was already running when the add-on restarted finishes on the relative-humidity comparison rather than the absolute one.
- Point the repository and the install instructions at `github.com/glutter/genvexassistant`.

## 1.75

- Fix the heat-loss guard walking the fan straight to normal speed during a humidity event: one count of sensor flicker across the moisture peak used to cost a whole fan speed with no ten-minute window ever measured, so the fan could reach normal speed 90 seconds into a shower and stay there.

## 1.74

- Add a heat-loss guard: in cold weather, humidity-driven ventilation now steps down one speed at a time and keeps each step only while the house is measurably still drying, instead of holding a high speed for hours and cooling the house.
- Arm the guard only below 23 C indoors and more than 5 C warmer inside than out, never below normal speed, never above 80 % humidity, and never against manual override, static mode or evening cooling.
- Judge drying on the mixing ratio (g water per kg dry air) rather than on relative humidity, so a room that cools during a probe is not misread as getting wetter.
- End shower boost on the same absolute-moisture comparison, which stops a boost from running on at speed 3 for hours after the house has cooled a degree.
- Show the guard on the dashboard as its own banner and as a chip on the humidity-recovery banner, and name its state in the per-poll fan decision log.
- Stop the dashboard from breaking when the supply temperature or the boost recovery target is unavailable.

## 1.73

- Stop the fan from cycling between two speeds when the unit refuses a setpoint: retries now back off from 2 minutes to 30 minutes and log a clear warning instead of rewriting every minute.
- Add a 3 % humidity deadband to every threshold so sensor jitter around 30/65/80 % no longer flips the fan target on each poll.
- Read the fan setpoint back from address 24 to tell a rejected write apart from a unit that keeps the setpoint but runs another duty.
- Pace the duty-is-zero recovery write and count failed writes, so a dropped link is no longer retried on every poll.
- Map supply duty to the nearest documented speed, removing the permanent phantom mismatch at 60 % duty.
- Reuse the last known bypass state for up to 3 failed reads instead of cancelling evening cooling.
- Log one fan decision line per poll and record `commanded_speed` and `supply_duty` in history, with a commanded-speed chart series.

## 1.72

- Remove committed household telemetry, device identifiers, and connection-identity logging.
- Rebuild release history and artifacts without personal defaults.
- Make local publishing fail safely and include every release input.

## 1.71

- Keep shower boost at its configured speed until humidity returns to the frozen pre-rise baseline, including at night.
- Update and shorten project documentation.

## 1.70

- Activate evening cooling only while the read-only bypass status confirms that the bypass is open.
- Prevent automatic cooling below 10 C outside or below 21 C indoors.
- Update the README with a current mobile dashboard screenshot.

## 1.69

- Keep a pending humidity boost distinct from an expired boost in live status and recovery logging.
- Emit the extended-recovery state only after a real, initialized boost deadline has elapsed.

## 1.68

- Migrate reduced `control_state` tables created by versions 1.59-1.65 by adding missing rollback compatibility columns.
- Verify that an existing reduced SQLite schema supports legacy recovery queries after startup migration.

## 1.67

- Prevent a newly detected humidity boost from deactivating while its fan-control deadline is still pending.
- Preserve the full configured boost window when a manual override temporarily delays automatic control.

## 1.66

- Keep unused legacy recovery columns as compatibility placeholders in newly created SQLite databases.
- Preserve rollback support to versions 1.56-1.58 without restoring legacy reads or writes in current control logic.

## 1.65

- Launch the local monitor with Maven's full runtime dependency classpath instead of the Linux-optimized add-on JAR.
- Restore SQLite native-library support for local macOS development without enlarging the deployed Home Assistant artifact.

## 1.64

- Preserve active, inactive, and unknown defrost states through poll results instead of flattening unknown to active.
- Report unavailable defrost evidence as `DEFROST UNKNOWN` while retaining conservative fan-write protection.

## 1.63

- Retry the defrost-critical extract-fan RPM read once before classifying defrost state as unknown.
- Keep all other optional telemetry at one attempt to preserve timely humidity control.

## 1.62

- Start the configured humidity boost duration when automatic fan control actually begins, rather than before optional telemetry reads.
- Preserve existing recovery deadlines after restart while safely initializing an interrupted pending boost.

## 1.61

- Removed the unused PostgreSQL `schema.sql`; runtime schema creation and migration are handled entirely by SQLite code.
- Removed the obsolete schema file from the local release script's staging list.

## 1.60

- Replaced stale local launch commands with Maven-based scripts that resolve the current project artifact and source layout.
- Removed obsolete PostgreSQL arguments from the monitor launcher and corrected local CLI, night-policy, humidity, and required-connection documentation.

## 1.59

- Removed obsolete `boost_min_end` and `rise_candidate` references from the humidity recovery schema and persistence queries.
- Kept existing databases compatible: legacy columns may remain physically present but are no longer read or written.

## 1.58

- Suspend active humidity recovery in monitor-only mode without deleting its persisted baseline and recovery state.
- Resume evaluation of the preserved recovery state when automatic control is enabled again.

## 1.57

- Treat defrost detection as active, inactive, or unknown instead of assuming missing extract-fan RPM means no defrost.
- Pause automatic fan writes conservatively when the supply fan is stopped and cold while extract-fan RPM is unavailable.

## 1.56

- Evaluate humidity rises immediately after control-critical readings, before polling optional telemetry.
- Limit optional datapoint reads to one attempt so unavailable secondary sensors cannot repeatedly delay humidity boost detection.

## 1.55

- Limited automatic nighttime ventilation to speed 2 unless the current humidity rise still meets the configured delta threshold.
- Kept automatic control running when optional temperature, extract-fan, or bypass datapoints time out, while retaining strict checks for control-critical readings.
- Reduced repeated fan writes by tracking acknowledged commands and retrying persistent observed mismatches after a grace period.
- Serialized the maintenance restart sequence and blocked restart, manual ventilation, and static-speed writes while monitor-only mode is active.
- Rejected malformed manual-control requests and capped their duration at 24 hours instead of silently changing invalid values.
- Added startup and add-on schema validation for unsafe intervals, fan levels, humidity values, cooling settings, and ambiguous night schedules.
- Made add-on option loading fail fast on malformed configuration while retaining explicit defaults for upgrades from older versions.

## 1.54

- Replaced overlapping humidity rules with explicit INACTIVE, BOOST, and RECOVERY phases driven by one shared policy.
- Compare against the rolling historical average so stable humidity does not boost, while a configured rise starts the full-speed BOOST phase.
- Run the configured boost speed for the complete boost window, then recover at speed 2 until the hysteresis target is reached; absolute humidity and cooling can still demand more.
- Simplified persisted recovery state without requiring a database migration, and cap larger legacy recovery-tolerance values for startup compatibility.

## 1.53

- Prevented normal humidity drift from triggering recovery at the exact configured rise threshold.
- Let the candidate baseline follow the historical average during gradual changes instead of remaining fixed at a stale low value.
- Stop recovery once humidity returns to the rise-threshold boundary, avoiding unnecessary ventilation toward the original baseline; the dashboard now reports this less aggressive target.

## 1.52

- Adjusted the dynamic humidity-boost recovery speed logic to smooth out fan speed shifts, keeping it at speed 2 if the humidity delta is less than twice the rise threshold.
- Updated documentation in the Home Assistant add-on's configuration interface to match the updated recovery-speed delta behavior.

## 1.51

- Added verified read-only bypass status from datapoint 53 to live telemetry, SQLite history, and time-bucketed history responses.
- Added a compact live bypass tile with distinct open, closed, and unknown icons plus a toggleable stepped open/closed graph series.
- Clarified that evening cooling currently controls fan speed only; bypass operation remains with the Genvex controller because no bypass write address has been verified.
- Prevented an optional bypass timeout from invalidating a fan command in the same poll, and aligned live/history bypass JSON values as boolean or null.
- Fixed gradual humidity rises being absorbed by the moving average, preserved stronger evening-cooling targets during recovery, and honor the complete configured initial recovery window.
- Persist humidity recovery across add-on restarts, including its frozen pre-rise baseline, while respecting disabled boost and monitor mode at startup.

## 1.50

- Replaced the fixed humidity-boost cutoff with recovery against the persisted pre-rise humidity average; elevated humidity now keeps ventilation active beyond the initial boost window, including at night.
- Detects gradual increases against the historical average instead of requiring the full rise within one polling interval.
- Made recovery fan speed follow the remaining humidity delta, stepping down as the historical baseline is approached while preserving manual, static, cooling, night, and high-humidity priorities.
- Added configurable baseline window and recovery tolerance, plus dashboard status for the initial and extended recovery phases.

## 1.49

- Restored nighttime humidity protection so high and very-high humidity can override quiet speed even when cooling is unavailable, while preserving warm-night cooling behavior.
- Moved Home Assistant publishing off the polling thread with latest-value coalescing, kept sun-state network access outside the Genvex lock, and normalized monitor/manual/static/boost state transitions.
- Added explicit unavailable-datapoint handling, allowing optional temperature gaps while rejecting unavailable control-critical values before they reach fan logic or telemetry.
- Separated observed fan speed from acknowledged commanded speed and made live API snapshots atomic, preventing mixed pre-command/post-command samples and stale countdowns.
- Fixed history timestamps to explicit UTC, replaced row-count downsampling with newest-inclusive time buckets, and added the missing timestamp index during runtime migration.
- Added regression coverage for nighttime humidity priority, unavailable datapoints, UTC history buckets, newest-row retention, and runtime index creation.

## 1.48

- Made useful warm-night cooling override quiet night speed: the reported 23.7°C indoor, 16.7°C outside, and 23.1°C supply conditions now start at speed 2, including after midnight.
- Reserve speed 3 for insufficient cooling progress, preserve acknowledged fan speed in the dashboard immediately, and return to speed 1 when cooling is no longer useful.

## 1.47

- Fixed dashboard fan controls after the per-poll connection change by giving commands fresh serialized sessions, returning validation/device errors, and recording control state only after acknowledgement.
- Hardened UDP response handling against delayed or foreign packets by validating endpoint, session IDs, sequence, packet lengths, command envelope, and checksum; failed handshakes now close their sockets.
- Fixed ignored `normal_speed` and `humidity_low_threshold` settings, kept fan speed monotonic as humidity rises, aligned standalone defaults with add-on defaults, and corrected shorter boost durations being extended to ten minutes.
- Reduced control latency by releasing the Genvex lock before database and Home Assistant I/O, cleared expired manual override state, and enforced mutually exclusive monitor/static modes.
- Added regression coverage for packet correlation, humidity thresholds, and boost duration boundaries.

## 1.46

- Fixed recurring datapoint timeouts by establishing a fresh Genvex UDP session for every polling cycle instead of reusing a session after the unit's idle timeout.
- Abort the current poll after the first datapoint exhausts its retries, avoiding repeated timeouts across all remaining datapoints and recovering on the next scheduled poll.

## 1.45

- Added toggleable history series for supply, indoor/extract, outside, and exhaust temperatures, humidity, fan RPM, and fan speed.
- Added backward-compatible SQLite migration and persistence for the additional temperature and fan-speed history values; older rows remain valid and render as gaps where data was not recorded.
- Updated the dashboard screenshot and responsive chart controls, including a dedicated fan-speed axis and reduced mobile time-label density.

## 1.44

- Redesigned the dashboard around a compact live-climate overview, side-by-side control panels, and a clearly separated history view.
- Added responsive mobile layouts, consistent controls and icons, live connection/update status, clearer active-mode banners, and reduced chart label density.
- Moved system restart into collapsed maintenance controls and fixed duplicate version metadata in the add-on configuration.

## 1.43

- Fixed outside, exhaust, and extract/indoor temperatures displaying 30°C too high by applying the configured raw calibration offset consistently to all temperature registers.
- Added regression coverage for the reported readings: 18.4°C supply, 24.0°C indoor/extract, 17.2°C outside, and 19.7°C exhaust.
- Applied the same shared calibration to the standalone status API and clarified the legacy `temp_supply_offset_raw` option semantics.

## 1.42

- Added configurable indoor cooling triggers: `cooling_start_temp` starts evening cooling and `cooling_stop_temp` stops it, allowing users to tune comfort and noise independently.
- Preserved existing behavior with defaults of 22.5°C to start and 22.0°C to stop, including automatic migration from the previous `cooling_target_temp` setting.
- Invalid ranges fail closed and log a clear error instead of running cooling without hysteresis.

## 1.41

- Added sunset-aware evening cooling using supply, outside, and extract/indoor temperatures. Cooling runs until quiet night mode, starts at speed 2, latches at speed 3 after insufficient progress, and stops with temperature deadbands as indoor/outdoor conditions converge.
- Added outside, exhaust, and extract/indoor temperatures to the live dashboard and Home Assistant sensors.
- Fixed rapid-rise humidity boost detection, which existed but was never called from the polling loop, and made `boost_enabled` effective without overriding steady high-humidity control.
- Added a startup `monitor_only` add-on option, defaulting to automatic control so configured cooling and humidity rules remain active after restart. Runtime dashboard mode changes last until the add-on restarts.
- Upgrading to 1.41 enables automatic control by default; set `monitor_only` to true before starting the add-on for passive telemetry only.
- Added Home Assistant HTTP timeouts so an unavailable Core API cannot block the monitoring loop indefinitely.

## 1.40

- **Fixed Fan Speed Display bug**: Derives fan speed dynamically from actual EC-motor duty cycle (register 18) and RPM. This fixes the `-1` Fan Speed display bug during startup or when running in passive monitoring mode.
- **Unified UX & System Control**: Replaced conflicting checkboxes with a single mutually exclusive "System Control Mode" dropdown (Auto Control, Static Fan Speed, Passive Monitor).
- **Interactive Alerts & Banners**: Added live dashboard notification banners to visually highlight when a rapid humidity shower boost or a manual ventilation override is actively running, showing time remaining.

## 1.39

- The Redundancy: The identical logic for evaluating if a given time falls in the "night" interval was copied inline in two different places in HumidityMonitor.java (updateFanSpeed and checkBoostLogic).

- The Bug: The inline check (now.isAfter(NIGHT_START) || now.isBefore(NIGHT_END)) has a classic bug: if the start time is configured to be before the end time on the same day (e.g. 01:00 to 04:00), then every hour after 01:00 (such as 12:00 noon or 18:00 evening) triggers as "night".

- The Fix: Refactored that logic into a single robust helper method isNight(LocalTime time) that handles both same-day (non-crossing) and multi-day (midnight-crossing) intervals correctly under all custom Home Assistant configurations:

## 1.38

- **Historical Data View**: Added daily, weekly, and monthly chart views with smart downsampling.
- **Control Mode Toggle**: Added a runtime switch to toggle between "Active Control" and "Monitor Only" modes.
- **UI UX Improvements**: Added quick-action buttons for 30m, 1h, and 2h manual boost.
- **Backend Optimization**: Refactored API handlers for better JSON parsing and reduced duplication.

## 1.37


- Added **Static RPM Mode**: Manual override to set a fixed fan speed that bypasses humidity-based control.
- Extended data retention period from 14 days to **1 month**.
- New `/api/fan/static` endpoint for enabling/disabling static mode via API.
- Dashboard updated with Static RPM Mode controls.

## 1.32

- Fixed RPM chart scaling (set max to 4000).
- Updated demo image.

## 1.31

- Fixed chart resizing issue (endless expansion).
- Improved chart container stability.

## 1.30

- UI Overhaul: Dark Mode and Mobile Friendly design.
- Updated Chart.js configuration for better visibility in dark mode.

## 1.29

- Fixed SLF4J warning by adding slf4j-simple logging implementation.

## 1.28

- Version bump to fix update triggers in Home Assistant.
- Documentation updates.

## 1.26

- Reverted Java runtime to Java 17 LTS for compatibility.
- Removed RPM-based control.
- Adjusted humidity control logic:
  - **Very High Humidity** (default 80%) -> Speed 3 (Boost)
  - **High Humidity** (default 65%) -> Speed 2 (Normal)
  - Below High Humidity -> Speed 1 (Low)
- Added `humidity_very_high_threshold` configuration option.

## 1.24

- Upgraded Java runtime to Java 21 LTS.
- Added RPM-based fan control: Maintains target RPM (default 2000) when humidity exceeds threshold (default 65%).
- Added configuration options for RPM control.
