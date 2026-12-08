# Player is currently a Darkener item: replace the existing item with the newly chosen one.
execute store result storage darkeners:temp id int 1 run scoreboard players get @s dk_id
function darkeners:gui/swap_macro with storage darkeners:temp
