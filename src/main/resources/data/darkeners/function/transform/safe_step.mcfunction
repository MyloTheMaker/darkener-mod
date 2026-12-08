execute if block ~ ~ ~ #darkeners:safe if block ~ ~1 ~ #darkeners:safe run return run tp @s ~ ~ ~
execute if score #try dk_next matches 16.. run return 0
scoreboard players add #try dk_next 1
execute positioned ~ ~1 ~ run function darkeners:transform/safe_step
