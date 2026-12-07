# BorderReturn

Sends players who end up outside the world border back to spawn, and can schedule border shrinks.

## Installation

1. Download `BorderReturn-1.1.0.jar` and drop it into your server's `plugins/` folder.
2. Start (or restart) the server. `plugins/BorderReturn/config.yml` is created on first start.
3. Edit the config if you want, then run `/borderreturn reload` or restart.

**Requirements:** Paper (or a Paper fork such as Purpur/Pufferfish) **1.21.x**, Java 21+. No other plugins are required. Folia is not supported.

## What it does

After you shrink or move the world border, players can still be stranded outside it (logged out there, or in ships, elytra, boats). BorderReturn checks players every couple of seconds and teleports anyone outside the border to your spawn.

It can also run **scheduled border shrinks** at an exact date and time, instantly or smoothly, and re-runs a missed one as soon as the server starts.

## Commands

| Command | What it does |
|---|---|
| `/borderreturn check` | Show the spawn target, border sizes and send anyone outside back now |
| `/borderreturn schedule` | Show scheduled shrinks and their status |
| `/borderreturn reload` | Reload `config.yml` |

Alias: `/breturn`

## Permissions

| Permission | Default | Description |
|---|---|---|
| `borderreturn.admin` | op | Use `/borderreturn` |
| `borderreturn.bypass` | false | Never sent to spawn when outside the border |

## Configuration

```yaml
message: "&eYou were outside the border, so you were sent to spawn."
check-interval-seconds: 2
margin: 0                     # extra blocks inside the border that also count as outside
worlds: [world, world_nether, world_the_end]   # or ["*"] for every world
spawn-world: world            # use that world's spawn
spawn-override:               # or use exact coordinates
  enabled: false
scheduled-shrinks: {}         # see config.yml for an example entry
```

## FAQ

**Does it need a world border plugin?** No, it uses the vanilla world border.

**Works with AuthMe / Multiverse?** Both are optional soft dependencies. Neither is required.

**Is a shrink schedule created for me?** No. `scheduled-shrinks` is empty by default.

## Support, source and licence

- Authors: MaxJumper_ and Casual_DAViD
- Licence: MIT (see `LICENSE`). Source: https://github.com/Maxjumper940/BorderReturn
- Found a bug? Open an issue on the project's Issues link, with your server version and the console error.

## Build

```
mvn package
```

The jar is written to `target/`.
