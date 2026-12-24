#!/usr/bin/env bash
# Usage: check-text-filters.sh <output of "aapt dump xmltree app.apk AndroidManifest.xml">
#
# Gulp 1.10.0 was refused by some phones ("package non valide"): its manifest had a second SEND text/plain filter next
# to GulpActivity's. Exactly one filter may take text/plain, except those whose only action is PROCESS_TEXT (the menu
# of a selected text), which are not share targets. Any other action (SEND, SEND_MULTIPLE, VIEW…), alone or next to
# PROCESS_TEXT, counts. No filter found at all is a failure too: the dump could not be read.
set -euo pipefail

LC_ALL=C awk '
  function close_filter() {
    if (inside && plain) { if (actions == 1 && process == 1) selection++; else shared++ }
    inside = 0
  }
  { indent = match($0, /[^ ]/) }
  # An element at the level of the open filter (or above it) ends that filter.
  $1 == "E:" {
    if (inside && indent <= level) close_filter()
    if ($2 == "intent-filter") { inside = 1; level = indent; plain = 0; actions = 0; process = 0 }
    element = $2
  }
  inside && element == "action" && /android:name\(/ {
    actions++
    if (index($0, "=\"android.intent.action.PROCESS_TEXT\"")) process++
  }
  inside && element == "data" && /android:mimeType\(/ && index(tolower($0), "=\"text/plain\"") { plain = 1 }
  END {
    close_filter()
    printf "Filtres text/plain : %d de partage, %d de sélection de texte\n", shared, selection
    if (shared > 1) { print "::error::Plus d\047un filtre de partage text/plain dans le manifeste."; exit 1 }
    if (shared < 1) { print "::error::Filtre de partage text/plain introuvable : manifeste illisible ou filtre retiré."; exit 1 }
  }
' "$1"
