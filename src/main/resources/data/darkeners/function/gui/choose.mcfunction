scoreboard players operation @s dk_skin = #v dk_next
function darkeners:gui/lookup_item
function darkeners:gui/chosen_msg with storage darkeners:temp pick
execute if score @s dk_state matches 1 run function darkeners:gui/swap_live
