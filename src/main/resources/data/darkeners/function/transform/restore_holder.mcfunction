$tp @a[scores={dk_state=1,dk_id=$(id)}] @s
$execute as @a[scores={dk_state=1,dk_id=$(id)}] at @s run function darkeners:transform/safe_spot
$gamemode survival @a[scores={dk_state=1,dk_id=$(id)}]
$scoreboard players set @a[scores={dk_state=1,dk_id=$(id)}] dk_state 0
$scoreboard players set @a[scores={dk_id=$(id)}] dk_id 0
$scoreboard players set @a[scores={dk_id=$(id)}] dk_missing 0
$clear @a *[minecraft:custom_data~{darkener_id:$(id)}]
$kill @e[type=minecraft:item,tag=darkener_item,nbt={Item:{components:{"minecraft:custom_data":{darkener_id:$(id)}}}}]
