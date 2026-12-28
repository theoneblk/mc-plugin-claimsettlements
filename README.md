# mc-plugin-claimsettlements

> [!WARNING]
> **AI-generated content.** This repository is comprised of AI-generated content, including its code,
> tests, documentation and configuration. Review it yourself before relying on it.

A Paper plugin that connects GriefPrevention's claims with WorldCore's
settlements:

- Players cannot claim land in a settlement.
- Land a player claims becomes a settlement.

It has no configuration, commands or permissions.

## Install

1. Install the latest WorldCore and GriefPrevention 18. Both are required.
2. Put `ClaimSettlements-<version>-<paper target>.jar` in `plugins/` and start
   the server.

## Claiming in settlements

A new claim, or a larger one, is refused if it takes land in a settlement. The
action bar names the settlement. This includes the settlements WorldCore makes
around structures such as shipwrecks; its `config.yml` sets which ones.

- Height is ignored, because claims reach the sky and grow downwards.
- Administrative claims are allowed, so you can protect a settlement with one.
- Claims that were there before the settlement stay. They can shrink, but not
  take more of it.

If GriefPrevention's automatic claim for a new player's first chest protects
only the chest (radius 0), GriefPrevention says the chest is protected even when
the claim was refused. Its warning that the chest is unprotected is the correct one.

### Region tags

Two WorldCore region tags make exceptions:

- `claimsettlements:allow_claims` on a settlement lets players claim there, such
  as at a shipwreck. A village keeps its reputation rules.
- `claimsettlements:no_claims` closes any place to player claims: a base region,
  an overlay or a settlement. It wins where another place allows claims.

Add one with `/wc region tag <region> add claimsettlements:no_claims`. Claims that
were there before stay, as above. A base region is about 512 blocks across; for a
smaller place, make an overlay with `/wc pos1`, `/wc pos2` and `/wc overlay create`.

## Claims as settlements

Every player claim gets a settlement named after its owner, such as `Steve's
Claim`. It follows the claim when that is resized, transferred or deleted.
Existing claims get theirs when the server starts. Their WorldCore type is
`PLAYER_CLAIM`. Administrative claims and
subdivisions do not become settlements.

- `/wc settlement rename` works, and the name lasts until the claim changes
  hands.
- A settlement deleted with `/wc settlement delete` comes back when its claim
  changes or the server restarts. Delete the claim instead.
- A claim that spans more than 256 chunks in x or z is too large for a
  settlement. The console says so.
- WorldCore knows the claim's owner as the settlement's landowner. The property
  `claimsettlements:claim` holds the claim's id.

## Building

```
make test        # run the test suite
make build       # test and build a jar for the default Paper target
make build-all   # test and build a jar for every supported Paper target into dist/<target>/
make clean       # remove all build output
```

The version comes from git tags, so the build needs at least one commit.
