scoreboard players add #next dk_next 1
scoreboard players operation @s dk_id = #next dk_next
scoreboard players set @s dk_state 1
scoreboard players set @s dk_missing 0
execute store result storage darkeners:temp id int 1 run scoreboard players get @s dk_id
function darkeners:gui/lookup_item
function darkeners:transform/spawn_item with storage darkeners:temp
gamemode spectator @s
