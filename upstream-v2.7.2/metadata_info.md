Metadata files are an optional way of letting the mod loader know which versions of the game and any other mods your mod is compatible with.
By default, the mod loader will look at which passage each mod adds or overwrites, and it will then show a warning if multiple mods add or overwrite the same passage.
Using metadata, this behavior can be customized. If a mod does not include metadata, the default behavior is used.

Metadata is stored as a YAML file with the `.meta` extension in your mod's .zip/.xcl archive.
It can be anywhere in the folder structure.
If there are multiple `.meta` files in the archive, the mod loader will only pay attention to the first one it finds, so mod authors are encouraged to make sure there is only one such file in the mod's archive.

Metadata can also be included in a standalone `.twee` file mod by including the yaml before the first passage between `# meta` and `# /meta` lines.
These lines are only required if the mod is a single `.twee` file; a standalone metadata file should be valid YAML.

It requires at least the following contents:

```yaml
metaVersion: 1
name: "MyMod"
version: "1.0.0"
author: "Me!"
```

`metaVersion` refers to the version of the metadata itself, and should (for now, at least) always be 1.
`name`, `version`, and `author` are hopefully self-explanatory.

A `baseGameVersion` section can be added to specify which version of the base game you've made your mod for. Generally, you'll want to specify the version you are working in as the minimum. See below for all the ways to specify versions.

You can also add a `url` item, which could for example link to LL. This is not used yet, however.

You can now add a `loversLabId` for the mod loader to be able to check against Chloe's database of mod updates for mods the user has installed that have available updates. This ID is the numeric part at the beginning of your mod's LL url. For example, the mod loader's url is https://www.loverslab.com/files/file/25582-xcl-x-change-life-mod-loader-utility/, so its ID would be 25582.

For the `baseGameVersion`, as well as for all the version specifications below, you can either:
  - Use the key `exactly` to specify that the version must be an exact match
    ```yaml
    baseGameVersion:
      exactly: "0.17f"
    ```

  - Use the key `atLeast`, `atMost`, or both:
    ```yaml
    baseGameVersion:
      atLeast: "0.16f"
      atMost: "0.17f"
    ```
    
  - Use the key `before` in place of `atMost` to match any version up to the one specified, but not that one
    ```yaml
    baseGameVersion:
      atLeast: "0.23.0"
      before: "0.25.0"
    ```

Next up, you can specify a list of mods which your mod is known to be compatible with.
_You only need to do this if the default compatibility checker is giving false-positives or false-negatives._

For example, let's say I made a mod called "Pub Prostitute". It does a lot of the same stuff as Bar Whore, but I've written it in a way that it checks whether Bar Whore is installed and if so, ensures that both that mod and my own function correctly.
I can specify this in the metadata like so:

```yaml
compatibleMods:
  - name: "Bar Whore"
    loversLabId: "25582"
    version:
      atLeast: "1.0.3"
    loadMyMod: "AFTER"
```

This will tell the compatibility checker to ignore any conflicts with Bar Whore, so long as at least version 1.0.3 is being loaded.
If Bar Whore is missing entirely, nothing will happen. If an older version is loaded, a warning will be shown.
This also tells the loader to load my mod after Bar Whore, meaning that my mod's passages will override those in Bar Whore if they have the same name, and not the other way around.
You could also set this to "BEFORE" or "ANY" (which is the default if none is specified).
A value of "ANY" (whether explicitly or defaulted) will not enforce any order between the two, but will still ignore the conflicts.
Related mods may now also include an optional `loversLabId` so the user will have a link to the required and supported mods. You can technically put it on incompatible and equivalent mods, but there's not much of a reason to.

If my mod actually needs Bar Whore to be present in order to function, I can instead list it in `requiredMods`:

```yaml
requiredMods:
  - name: "Bar Whore"
    loversLabId: "25582"
    version:
      atLeast: "1.0.3"
```

Note that `loadMyMod` is missing. When using `requiredMods`, the default is to load your mod after all its requirements.
If for some reason you need your mod loaded before one it requires, you can add `loadMyMod: "BEFORE"` to override that default behavior.
If any mods listed in `requiredMods` are not loaded, or if their versions don't match the specification, a warning will be shown.


You can also do the opposite. Let's say my mod and Bar Whore don't actually override each other's passages, but due to some code shenanigans or whatever, they don't work together:

```yaml
incompatibleMods:
  - name: "Bar Whore"
    version:
      atMost: "1.0.3"
```

This way, if Bar Whore version 1.0.3 or earlier is loaded, a warning will be shown.

Finally, you can mark your mod as a drop-in replacement for another mod (or other mods). In this example, I wrote Pub Prostitute because Bar Whore had been abandoned. I wanted to update it for a new release, but other mods still require Bar Whore. I can claim that I do all the things Bar Whore version 1.0.3 does in the `equivalentMods` section:

```yaml
equivalentMods:
  - name: "Bar Whore"
    version:
      exactly: "1.0.3"
```

If Pub Prostitute is loaded instead of Bar Whore, the mod loader will still consider the requirements and compatibilities for mods that require Bar Whore satisfied if version 1.0.3 of Bar Whore would satisfy them.
If Pub Prostitute and Bar Whore are both loaded, a warning will be shown.

`requiredMods`, `compatibleMods`, `incompatibleMods`, and `equivalentMods` are all YAML lists, so you can specify as many mods in each section as you'd like. Entries are set apart with a `-` at the beginning.

Example of a complete `.meta` file:
```yaml
metaVersion: 1
name: "Pub Prostitute"
version: "0.0.1"
loversLabId: "25582"
author: "Me!"
baseGameVersion:
  atLeast: "0.17f"
  before: "0.18"
compatibleMods:
  - name: "Bar Whore"
    loversLabId: "25582"
    version:
      atLeast: "1.0.3"
  - name: "Another Mod"
    loversLabId: "25582"
    version:
      exactly: "1.5"
incompatibleMods:
  - name: "Cafe Courtesan"
    version:
      before: "1.0.0"
  - name: "Bad Mod"
    version:
      before: "3.2"
equivalentMods:
  - name: "Tavern Tramp"
    version:
      exactly: "1.0.0"
```