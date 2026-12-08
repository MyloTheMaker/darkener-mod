execute store result storage darkeners:temp id int 1 run data get entity @s Item.components."minecraft:custom_data".darkener_id 1
data modify storage darkeners:temp item set from entity @s Item.id
function darkeners:return/give_to_returner with storage darkeners:temp
