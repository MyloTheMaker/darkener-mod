$give @a[tag=dk_returning,distance=..$(range),limit=1,sort=nearest] $(item)[minecraft:custom_name='{"text":"Darkener #$(id)","color":"dark_aqua","italic":false}',minecraft:custom_data={darkener_item:1b,darkener_id:$(id)}]
$kill @e[type=minecraft:item,tag=darkener_item,distance=..2,nbt={Item:{components:{"minecraft:custom_data":{darkener_id:$(id)}}}}]
