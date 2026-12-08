# Run as the Darkener, at its just-teleported position. Moves it up to the first spot
# where both its feet and head blocks are free (not inside terrain). If none is found
# within 16 blocks it stays where it was teleported (the carrier's position).
scoreboard players set #try dk_next 0
function darkeners:transform/safe_step
