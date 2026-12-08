execute store result storage darkeners:temp id int 1 run data get entity @s Item.components."minecraft:custom_data".darkener_id 1
execute unless dimension minecraft:overworld run function darkeners:track/restore_from_item with storage darkeners:temp
