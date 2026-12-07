stochastic

 — 8:26 PM
Kind of restarting the conversation some people were having a bit ago - how difficult would it be to (optionally) have the mod loader check the url provided in a mod's meta file and if that url is a git repository, update to the latest release in said repository, the way neovim plugins mostly work?
togashikokujin

 — 8:30 PM
Conceptually, the work shouldn't be too difficult. We'd just have to define pretty well what it would look like.
stochastic

 — 9:52 PM
What would you need from me?
togashikokujin

 — 9:58 PM
I think we need to define things like: would it use the entire repository, or a defined path inside it, e.g. a dist/ directory? Would it pull head, most recent tag, specifically formatted commits?

I do think that rather than checking the existing URL to try to figure out if it's a git repository, we'd make it an explicit opt-in by having the metadata value named something like git-url, then we know whether it is updatable that way without having to make any network requests or guesses based on structure of something.

I also feel like we'll have to make it very simple from the mod author's side of things if we have any hope of getting buy-in from more than one or two authors.
We'd also want to make sure it was transparent about main game version requirements, in case I'm someone who likes playing on 0.X until 0.Z comes out for some reason. I wouldn't want my mods that got updated for version 0.Y to be updated on me
I know that there are some people who get very nervous about random things they download off the internet making network requests, so I'd probably want to make it behind a feature flag. But that comes at the cost of the people who don't know to enable it missing out, unless we put some clear messaging in there. Maybe a dialog when the user first updates to a version with that feature that gives them a chance for informed opt-out/in?
I don't bring any of this up to be negative, I think it's a cool idea but I want to think through what I can before I do it.
stochastic

 — 10:04 PM
I think "most recent tag", perhaps with an opt-out mechanism, like if the annotation is "no auto" or something. git tags are entirely optional, so they aren't getting created accidentally or anything
stochastic

 — 10:05 PM
I agree that it should be off by default, and probably enabled on a per-mod basis unless someone checks a separate "auto update all possible mods"
stochastic

 — 10:06 PM
Of course, I think these are all very reasonable questions
togashikokujin

 — 10:07 PM
Hmmmm, yeah maybe some UI element that notifies the user that a mod is capable of auto-update, then they enable it for that one. And yeah, I like the "always auto update if possible" setting for people who are comfortable with it.
stochastic

 — 10:07 PM
Yeah, a UI element would be nice for sure
togashikokujin

 — 10:09 PM
And maybe we pull down the mod's metadata file if it has one, validate it against current state so we can warn the user "hey this mod's update is for >=0.22.1, you're on 0.22.0"
stochastic

 — 10:09 PM
I think pulling head or generally tracking main/master is a bad idea; mod authors that use git are probably not going to make sure that every single commit to main is ready for users
togashikokujin

 — 10:09 PM
Yeah definitely
I know I almost always do my work in branches, but we can't expect that from everyone
stochastic

 — 10:10 PM
On the other end, requiring special formatting or very specific tag annotations is a recipe for lots of "I can't get it to work right"
stochastic

 — 10:11 PM
I don't use branches very often when I'm working on my solo projects
togashikokujin

 — 10:12 PM
I guess if it's just for myself I might not, but any time I want to have something I can share with someone else I do. Just makes it easier for my brain to always have main in a state where it works if someone else looks at it.
stochastic

 — 10:12 PM
But I do put tags in the git repository for releases (when I remember to)
togashikokujin

 — 10:12 PM
Yeah there's that too
So yeah, I think as long as we're clear in defining that it would pull the most recent tag from the repository, that wouldn't be too big an ask
Just setting up a git repository will be a bit of a hurdle for the less technically inclined, if they're able to set it up they should be able to create tags in it.
stochastic

 — 10:13 PM
gitlab supports tags and "releases" so anyone that's using gitgud has a gui for that if they're afraid of git tag
togashikokujin

 — 10:14 PM
Yeah I use it, since I'll be making a release in the gui it's easier to just go ahead and make the tag there when I merge the branch
stochastic

 — 10:14 PM
Off the top of my head this feels like the best procedure, but I'm certainly open to other arguments
togashikokujin

 — 10:15 PM
Agreed, I feel like the only ways it can go wrong are:
 
I didn't want that to go out! ...then why did you tag it?
My update isn't going out! ...you have to tag it.
stochastic

 — 10:15 PM
I think the key features are something like 1) it has to be deliberate on the part of the mod dev 2) it has to be easy to do
stochastic

 — 10:16 PM
These make sense; I don't think we'll see a lot of the first one
togashikokujin

 — 10:17 PM
I think we would even be able to support rolling back a bad version, if we don't go by "is it after the one we've pulled" but just by "is it different from the one we've pulled"
They would just be able to delete the tag and have it roll users back to the previous one
stochastic

 — 10:17 PM
That makes sense
Do you think it's better to use the tags themselves, the version in the meta, or the git commit?
Example: I release a new version, which has a small typo. I patch the typo. If I remove the previous tag and tag the newest commit, should the mod loader recognize that it's a commit behind and update, or should it see the same tag or version and decline to update?
togashikokujin

 — 10:21 PM
I think it would be most consistent if we compared by commit hash
stochastic

 — 10:21 PM
I know the answer on my end is "I should bump the version and tag the new commit", but what if I don't?
togashikokujin

 — 10:22 PM
So we'd store the hash of the commit we have pulled, and if the hash of the commit under the most recent tag is different then we have an update to do
stochastic

 — 10:22 PM
So you store the commit hash once you've switched a mod to track git releases
You beat me to it
If the currently installed version of a mod is loaded from a zip, and there's a git-url present and the user decides to auto-update, how should the mod loader decide if it needs to update now? 
Assume we want to avoid updating unnecessarily, maybe because of large file sizes
Compare the current version number to the version number in the meta found in git?
togashikokujin

 — 10:27 PM
Yeah, I think that's a reasonable fallback
Though if we could do some rsync-style magic that just pulled down the differences in things, that would be pretty wizard
stochastic

 — 10:28 PM
Conceptually, just do a git pull?
togashikokujin

 — 10:29 PM
Conceptually, but from a state of not having any information about our beginning state
stochastic

 — 10:30 PM
I'm not claiming it's just that easy, but in concept that's what you'd want I think
togashikokujin

 — 10:30 PM
Yeah
stochastic

 — 10:30 PM
Actually, if you did a little git init magic in the folder where the unpacked mod lives, would be it basically that easy?
If the most recent tag's commit hash is not the same as the current commit hash in the local repository, run git pull?
togashikokujin

 — 10:34 PM
Maybe
stochastic

 — 10:34 PM
I have not thought that through, but it feels correct
togashikokujin

 — 10:35 PM
We're getting into more of the guts of git than I'm familiar with yet lol
stochastic

 — 10:35 PM
I thought you knew everything
togashikokujin

 — 10:37 PM
I like to keep up that appearance, don't tell anyone 😉
stochastic

 — 10:38 PM
Relevant: https://github.com/eclipse-jgit/jgit
togashikokujin

 — 10:39 PM
Yeah, I'm sure we'll be making use of that
stochastic

 — 10:41 PM
Alternatively: https://github.com/git24j/git24j