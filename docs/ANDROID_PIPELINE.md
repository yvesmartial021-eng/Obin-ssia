# Pipeline de livraison Android

La compilation Debug de l'application est indépendante de l'exécution des tests Robolectric. L'APK est vérifié et publié avant le lancement des tests unitaires, qui ne bloquent pas la publication en cas de limitation temporaire d'un dépôt Maven.
