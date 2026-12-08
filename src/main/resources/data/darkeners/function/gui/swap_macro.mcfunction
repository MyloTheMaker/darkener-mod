$clear @a *[minecraft:custom_data~{darkener_id:$(id)}]
$kill @e[type=minecraft:item,tag=darkener_item,nbt={Item:{components:{"minecraft:custom_data":{darkener_id:$(id)}}}}]
scoreboard players set @s dk_missing 0
$summon minecraft:item ~ ~ ~ {Tags:["darkener_item"],PickupDelay:0,Item:{id:"$(item)",count:1,components:{"minecraft:custom_name":'{"text":"Darkener #$(id)","color":"dark_aqua","italic":false}',"minecraft:custom_data":{darkener_item:1b,darkener_id:$(id)}}}}
