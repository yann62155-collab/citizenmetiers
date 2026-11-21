# Citizen Métiers (`citizenmetiers`)

Mod NeoForge **21.1.215** / Minecraft 1.21.1 pour le serveur RP Citizen. Seuls le patron, le gérant et les employés d'une entreprise **active** de Citizen Economy peuvent fabriquer les objets de leur métier.

| Métier | Réservé |
|---|---|
| Forgeron | Toutes les armures (vanilla + mods), beuglantes, cartons |
| Menuisier | Beuglantes, colis/cartons, tout `citizenmenuiserie` (portes à clé, clés, outils) |
| Restaurant / Taverne | Toute nourriture (vanilla + mods) et `drinkbeer`, sauf les aliments crus (`*raw*`) ; fumoir, marmite, poêle, fourneau, planche à découper, feu de camp avec nourriture |
| Poissonnier (+ Restaurant / Taverne) | Préparation et cuisson du poisson |
| Potionniste | Potions, flèches à potion, totems ; alambic |
| Banque | Aucune restriction |

Tout le monde peut pêcher, chasser et tuer les animaux ; c'est la fabrication et la cuisson qui sont réservées.

## Comment le métier d'une entreprise est trouvé
1. Forçage admin : `/metiers definir E-0003 potionniste` (`aucun` pour retirer, `auto` pour revenir à la détection).
2. Sinon, mots-clés dans le **secteur d'activité** puis le nom (ex. « Forge », « Taverne », « Alchimie », « Poissonnerie »).

## Commandes
- `/metiers` : voir ses entreprises et métiers
- `/metiers regles` : liste des fabrications réservées
- `/metiers statut` (admin) : vérifie toutes les entreprises (métier reconnu, emblème, entreprises inactives), le nombre d'entreprises actives par métier et le nombre d'objets/blocs trouvés par chaque règle
- `/metiers statut <matricule>` (admin) : détail d'une entreprise (métier appliqué et pourquoi, membres, ce qui leur est ouvert)
- `/metiers joueur <pseudo>` (admin)
- `/metiers definir <matricule> <metier|aucun|auto>` (admin)
- `/metiers test` (admin) : appliquer les règles à soi-même pour tester (les admins passent outre par défaut)
- `/metiers recharger` (admin)

## Configuration
`config/citizenmetiers.json` : métiers et mots-clés, règles d'objets (catégories `armure`, `nourriture`, `poisson`, `potion` + identifiants avec joker `*`), blocs réservés, entreprises forcées, menus ignorés (marchands villageois par défaut).

## Installation
Côté serveur suffit (aussi compatible joueurs console via Geyser). Requiert Citizen Economy ; sans lui, rien n'est bloqué.
