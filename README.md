# Citizen Métiers (`citizenmetiers`)

Mod NeoForge **21.1.215** / Minecraft 1.21.1 pour le serveur RP Citizen. Seuls le patron, le gérant et les employés d'une entreprise **active** de Citizen Economy peuvent fabriquer les objets de leur métier.

| Métier | Réservé |
|---|---|
| Forgeron | Toutes les armures (vanilla + mods), toutes les armes, armures et outils d'Ice and Fire, beuglantes, cartons |
| Menuisier | Beuglantes, colis/cartons, tout `citizenmenuiserie` (portes à clé, clés, outils, arcs), **tous les arcs et toutes les flèches** (vanilla + mods), sacs (Sophisticated Backpacks + sacoche et sac à dos de Citizen Réalisme), tonneau à bière et verre à bière vide (DrinkBeer), tout Macaw's Furniture et tout Sophisticated Storage |
| Restaurant / Taverne | Toute nourriture (vanilla + mods) et `drinkbeer`, sauf les aliments crus (`*raw*`) ; fumoir, marmite, poêle, fourneau, planche à découper, feu de camp avec nourriture |
| Poissonnier (+ Restaurant / Taverne) | Préparation et cuisson du poisson |
| Menuisier ou Librairie | Tous les objets d'Immersive Melodies (instruments) |
| Librairie (emblème LIB) | Tous les livres (vanilla et mods, sauf bibliothèques et livres de runes), affiches de Citizen Affiches, tables d'enchantement, livres enchantés appliqués à l'enclume |
| Concessionnaire (emblème CON) | Tout Create (+ Create New Age, Create Crafts & Additions) et Create Aeronautics : fabriquer, poser, utiliser les blocs et objets, monter dans les véhicules. Immersive Aircraft : **fabrication uniquement** réservée au concessionnaire ; tous les joueurs peuvent utiliser, placer et piloter les avions. (Manger les aliments de Create reste libre.) |
| Potionniste | Potions, flèches à potion, totems, parchemin de téléportation ; alambic |
| Banque | Aucune restriction |

## Parchemin de téléportation (potionniste)
Seuls les potionnistes peuvent le fabriquer : les autres joueurs doivent l'**acheter chez un potionniste**.
- Recette (établi) : poudre de glowstone en haut, perle de l'Ender – papier – perle de l'Ender au milieu, lapis-lazuli en bas.
- Clic droit : 5 s d'incantation sans bouger ni être blessé, puis téléportation au **spawn du monde** (depuis n'importe quelle dimension).
- **25 téléportations** par parchemin (barre d'usure + « Utilisations restantes » dans la description), puis il se consume. 30 s entre deux téléportations.
- Ne se répare pas et ne se combine pas (enclume, meule). C'est un papier vanilla marqué : aucun mod à installer chez les joueurs, marche aussi sur console.
- Admin : `/metiers parchemin [joueur]` pour en donner un.
- Réglages dans `config/citizenmetiers.json` → `parchemin` : métiers, temps d'incantation, délai, destination `[x, y, z]` (vide = spawn du monde).

Les mobs ne laissent plus tomber d'armes à leur mort (`retirerArmesDesMobs`).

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
- `/metiers parchemin [joueur]` (admin) : donner un parchemin de téléportation
- `/metiers test` (admin) : appliquer les règles à soi-même pour tester (les admins passent outre par défaut)
- `/metiers recharger` (admin)

## Configuration
`config/citizenmetiers.json` : métiers et mots-clés, règles d'objets (catégories `armure`, `nourriture`, `poisson`, `potion` + identifiants avec joker `*`), blocs réservés, entreprises forcées, menus ignorés (marchands villageois par défaut).

## Installation
Côté serveur suffit (aussi compatible joueurs console via Geyser). Requiert Citizen Economy ; sans lui, rien n'est bloqué.
