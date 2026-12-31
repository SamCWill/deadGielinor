spec:

Dead Gielinor will be a Runelite plugin which offers the user an additional challenge.
When the player first leaves tutorial island they will, from their perspective, be the only living thing in Gielinor.
This will be achieved by simply hiding all other players and NPCs from the user's view, creating the illusion that they are alone in the game world.
With all NPCs hidden, early game progresison changes dramatically. Quests become impossible to complete, and certain early game methods for training skills or obtaining resources are no longer available.
The players goal will be to restore all life to Gielinor which can be achieved by progressing their accounts.
Gaining skill levels, completing quests, completing achievements from the achievement diary, and completing combat tasks will reward the player with "Ressurection Rolls".
A roll can be spent to randomly select an NPC to be permanently restored to the game world.
The plugin will track which NPCs have been restored and ensure that they remain visible to the player once resurrected.


Generating the list of unlockable NPCs:
The list of unlockable NPCs will be informed by the OSRS wiki, which is a pretty accurate and comprehensive source of OSRS info.
A script should be run once every week or two which parses the wiki and updates the list of unlockable NPCs accordingly.
This ensures that the plugin remains up-to-date with any changes or additions to the game's NPC roster.

The wiki has categories: Monsters, Non-player characters. The script should scan these categories to identify all potential NPCs that can be unlocked in the plugin. 
Each wiki page should have one or more ids associated with the NPC it describes. The script should extract these ids and use them to uniquely identify each NPC within the plugin.
When an NPC is restored using a Resurrection Roll, the plugin should mark the corresponding id as restored to ensure that it remains visible to the player in future sessions.

The plugin should also provide a way for the player to view which NPCs have been restored and which are still locked, giving them a sense of progression and goals to work towards.
Additionally, the plugin should provide notifications or visual cues when a new NPC has been restored, reinforcing the player's sense of accomplishment and progress.
Certain NPCs must be excluded from the list. Specifically, temporary or event-specific NPCs that do not have a permanent presence in the game world should not be included as unlockable NPCs. For example, NPCs belonging to the Deadman Mode category. 
Additionally, any NPCs that are part of special events or limited-time content should also be excluded to maintain the integrity of the plugin's progression system.

Refer to existing plugins:
Existing Runelite plugins that manage NPC visibility or progression systems can serve as valuable references for implementing the mechanics of Dead Gielinor. Studying these plugins can provide insights into best practices for tracking NPC states, handling user interface elements, and ensuring smooth integration with the game client.
Examples: 
https://github.com/runelite/runelite/wiki/Entity-Hider for hiding and showing NPCs based on certain conditions.
https://github.com/Azderi/osrs-tcg for displaying a catalog of unlockables to the player, and allowing them to accumulate and use unlock rolls.


All plugin/scripts should be careful not to put an unnecessary load on the wiki by making excessive requests.



I'm imagining that when a player spends a Resurrection Roll to restore an NPC, they will see the sillhouettes of locked NPCs quickly alternating, slowing down, and eventually settling on one which will then be revealed as the restored NPC, providing a visually satisfying and rewarding experience for the player.



It's possible that the player makes some progress on a mobile device, then returns to the runelite client. In this case, the plugin should try to sunchronize the players progress, granting them any resurrection rolls that were earned on the other client.

Many of the NPCs in osrs are... useless to unlock. To make each unlock feel rewarding, lesser NPCs are grouped into small location-based unlocks. Every locked unlock, group or single NPC, is equally likely to be rolled.