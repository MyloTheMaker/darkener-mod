# Called when a transformed player no longer has the darkener tag.
# Restore them and remove the matching head so it cannot restore them later.
$gamemode survival @a[scores={dk_state=1,dk_id=$(id)}]
$clear @a *[minecraft:custom_data~{darkener_id:$(id)}]
$kill @e[type=minecraft:item,tag=darkener_item,nbt={Item:{components:{"minecraft:custom_data":{darkener_id:$(id)}}}}]
$scoreboard players set @a[scores={dk_state=1,dk_id=$(id)}] dk_state 0
$scoreboard players set @a[scores={dk_id=$(id)}] dk_id 0
$scoreboard players set @a[scores={dk_id=$(id)}] dk_missing 0
