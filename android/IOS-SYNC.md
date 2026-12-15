# Nog af te stemmen met iOS

Punten waar Android iets moest kiezen dat niet uit de iOS-code blijkt. Sander beslist; daarna gaat de regel weg.

- `3704d72`, tikken in Edit: op Android speelt tikken op een aflevering ook in Edit (zoals buiten Edit). Of iOS in Edit op een tik reageert, is niet op een iPhone gecontroleerd. Doet iOS dan niets, dan krijgt Android hetzelfde.
- `a2cdfa2`, feeds boven 8 MB: iOS haalt de hele feed op en geeft een fout als hij groter wordt dan 8 MB. Android leest de feed als stroom en stopt na 150 afleveringen. Een feed zonder opgegeven lengte waarvan de eerste 150 afleveringen in 8 MB passen, lukt op Android dus wel en op iOS niet. Moet Android in dat geval ook een fout geven (dan de hele feed blijven lezen tot het einde of tot 8 MB), of is dit verschil goed?
