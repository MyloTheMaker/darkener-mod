# Runs as a player who was holding a Darkener head in the Overworld and is now in a
# non-Overworld dimension (where their inventory was swapped out, so the head can't be seen).
# Reattach the Darkener to the carrier and restore it to Survival.
execute store result storage darkeners:temp id int 1 run scoreboard players get @s dk_held
# the head is still stored in this player's Overworld inventory; remember to remove it on return
scoreboard players operation @s dk_stale = @s dk_held
scoreboard players set @s dk_held 0
function darkeners:transform/carrier_restore with storage darkeners:temp
