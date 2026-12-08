scoreboard players set @s dk_found 0
execute store result storage darkeners:temp id int 1 run scoreboard players get @s dk_id
function darkeners:track/find_holders with storage darkeners:temp
function darkeners:track/find_dropped with storage darkeners:temp
execute if score @s dk_found matches 1 run scoreboard players set @s dk_missing 0
execute unless score @s dk_found matches 1 run scoreboard players add @s dk_missing 1
execute if score @s dk_missing matches 100.. run function darkeners:track/recreate_start
gamemode spectator @s
