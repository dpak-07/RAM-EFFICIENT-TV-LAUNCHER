# Recover Home

Google Home and FLauncher both resolved as HOME candidates on the Mi TV. Google Home was the active resolved activity during initial testing. PatchWall was disabled.

- `scripts\restore-original-launcher.bat --confirm` enables and selects Google Home.
- `scripts\restore-flauncher.bat --confirm` enables and selects FLauncher.
- To enable PatchWall as an explicit recovery action, run `adb -s <device> shell pm enable --user 0 com.mitv.tvhome.atv`.

The activity names were verified through package resolution. The recovery scripts require a confirmed switch to test end to end.
