# Ship Catalogue / Variant Editor (SCVE)
 
Provides an out of campaign mission, Ship Catalogue, that can show:
- a sorted list of all the ships in vanilla
- a sorted list of all the ships added by one of your mods
- ships that match your own filter, made in an in-game window (needs MagicLib)
- all ships with modules
- every variant you saved in the refit screen

Pick one with the Filters button (needs MagicLib) or by holding LEFT/RIGHT ARROW while clicking on the mission. Loadouts you change are remembered for each ship.

There's also a variant validator for modders which can catch things like using too much/too little OP, going over default caps/vents, invalid weapons, fighter shield efficiency, etc. Off for now: to use it, add a line with `SCVE_Validate` to `data/missions/mission_list.csv`.

No more relying on modders creating a showcase mission for you!

Other Features:
- Ship filters to avoid spoilers
- Weapon/wing filters so you can also look at only the relevant mod gear (or mod gear + vanilla (or [REDACTED]^2 weapons))
- Custom weapon, wing and hullmod filters, made in the same window (with MagicLib)
- With MagicLib, a Filters button on the mission screen to pick all of these, and one in the refit screen for the weapon, wing and hullmod filters. Without it, hold the keys from the mission text while clicking on the mission
- Perma-modding s-mods in case you want to try out some builds without loading the campaign and doing a bunch of console commands
- Saving any ship to a variant file, in main menu missions and the campaign. With MagicLib there are buttons for it in the refit screen, without it there's the {Save Variant} hullmod
- Officers on any ship in this mod's missions (or all main menu missions, see `data/config/settings.json`), with the personality and skills you pick. Click the officer button in the refit screen. Only with MagicLib (which needs LazyLib) enabled
  - Both are optional. Everything else works without them
