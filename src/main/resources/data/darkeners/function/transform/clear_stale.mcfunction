# Removes a leftover Darkener head (already restored in a dark world) from the carrier's Overworld inventory.
execute store result storage darkeners:temp id int 1 run scoreboard players get @s dk_stale
function darkeners:transform/clear_stale_macro with storage darkeners:temp
scoreboard players set @s dk_stale 0
