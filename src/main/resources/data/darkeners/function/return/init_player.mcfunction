scoreboard players set @s dk_seen 1
execute if dimension minecraft:overworld run scoreboard players set @s dk_prev 1
execute unless dimension minecraft:overworld run scoreboard players set @s dk_prev 0
