# Run as the player: /execute as <player> run function darkeners:gui/open
# Gives them access to the menu (tag dk_gui) and opens it.
tag @s add dk_gui
scoreboard players enable @s dk_pick
scoreboard players add @s dk_skin 0
function darkeners:gui/first_page
tellraw @s {"text":"Reopen this menu any time with /trigger dk_pick set 30003","color":"gray"}
