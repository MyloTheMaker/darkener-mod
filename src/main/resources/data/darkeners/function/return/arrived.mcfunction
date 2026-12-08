tag @s add dk_returning
execute store result storage darkeners:temp range int 1 run scoreboard players get #range dk_range
execute as @e[type=minecraft:item,tag=darkener_item,distance=..16] at @s run function darkeners:return/offer_nearby with storage darkeners:temp
tag @s remove dk_returning
