$execute as @a at @s if items entity @s container.* *[minecraft:custom_data~{darkener_id:$(id)}] run function darkeners:track/holder_found with storage darkeners:temp
$execute as @a at @s if items entity @s weapon.offhand *[minecraft:custom_data~{darkener_id:$(id)}] run function darkeners:track/holder_found with storage darkeners:temp
$execute as @a at @s if items entity @s armor.head *[minecraft:custom_data~{darkener_id:$(id)}] run function darkeners:track/holder_found with storage darkeners:temp
