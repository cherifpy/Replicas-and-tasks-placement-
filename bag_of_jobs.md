---
title: "Distribution de jobs sur un cluster"
author: ["Charles Prud'homme"]
weight: 4
description: "Modélisation et résolution du problème de Bag of Jobs"
hidden: false
---

## Etape 1: Modélisation mathématique

### Paramètres
- $D$ : nombre de jeux de données à traiter, $\forall i \in [0,D - 1]$:
    - $T_i$ : nombre de tâches de la donnée $i$
    - $D_i$ : durée de chaque tâche de la donnée $i$
    - $S_i$ : taille de la donnée $i$ à transférer
    - $A_i$ : heure d'arrivée de la donnée $i$
    - $K_i$ : type de la donnée $i$
- $N$ : nombre de noeuds disponibles sur la grille, $\forall j \in [0, N - 1]$:
    - $B_j$ : bande passante vers le noeud $j$
    - $P_j$ : cpu du noeud $j$
    - $M_j$ : capacité de stockage du noeud $j$

### Variables
$\forall i \in [0,D-1], \forall j \in [0,N-1]$:
- $t_{i,j}$ : indique si la donnée $i$ est transférée vers le noeud $j$
- $s_{i,j}$ : date de début du transfert de $i$ vers $j$
- $d_{i,j}$ : durée du transfert de $i$ vers $j$
- $e_{i,j}$ : date de fin du transfert de $i$ vers $j$

$\forall i \in [0,D-1], \forall j \in [0,T_i-1]$:
- $jn_{i,k}$ : noeud de traitement du job $k$ de la donnée $i$
- $js_{i,k}$ : date de début de traitement du job $k$ de la donnée $i$
- $jd_{i,k}$ : durée traitement du job $k$ de la donnée $i$
- $je_{i,k}$ : date de fin de traitement du job $k$ de la donnée $i$

$\forall i \in [0,D-1], \forall j \in [0,N-1]$:
- $r_{i,j}$ : date de libération (suppression possible) de la copie de $i$ sur $j$
- $\delta_{i,j}$ : durée d'occupation du stockage de $i$ sur $j$


### Domaines
$\forall i \in [0,D-1], \forall j \in [0,N-1]$:
- $dom(t_{i,j}) = \lbrace 0, 1 \rbrace$
- $dom(s_{i,j}) = [A_i, +\infty) $ 
- $dom(d_{i,j}) = \lceil \frac{S_i}{B_j} \rceil$
- $dom(e_{i,j}) = [A_i + d_{i,j}, +\infty)$ 

$\forall i \in [0,D-1], \forall k \in [0,T_i-1]$:
- $dom(jn_{i,k}) = [0,N-1] $
- $dom(js_{i,k}) = [A_i, +\infty)$ 
- $dom(jd_{i,k}) = [0, +\infty)$ 
- $dom(je_{i,k}) = [A_i, +\infty)$ 

$\forall i \in [0,D-1], \forall j \in [0,N-1]$:
- $dom(r_{i,j}) = [A_i, +\infty)$
- $dom(\delta_{i,j}) = [0, +\infty)$


### Contraintes

1. Cohérence tâches de transfert: 
$$s_{i,j} + d_{i,j} = e_{i,j} \quad\quad \forall i \in [0,D-1], \forall j \in [0,N-1]$$ 
2. Cohérence tâches de jobs: 
$$js_{i,k} + jd_{i,k} = je_{i,k} \quad\quad \forall i \in [0,D-1], \forall k \in [0,T_i-1]$$
3. Maintien de la durée d'un job sur un noeud
$$ jd_{i,k} = D_i \times C_{jn_{i,k}}  \quad\quad \forall i \in [0,D-1], \forall k \in [0,T_i-1] $$ 
4. Un job ne peut démarrer que si les données ont été transférées:
$$ \neg t_{i,j} \implies jn_{i,k} \ne j \quad\quad \forall i \in [0,D-1], \forall j \in [0,N-1], \forall k \in [0,T_i-1] $$
5. Un job ne peut démarrer qu'après le transfert:
$$ jn_{i,k} = j \implies js_{i,k} \geq e_{i,j} \quad\quad \forall i \in [0,D-1], \forall j \in [0,N-1], \forall k \in [0,T_i-1] $$ 
6. Si une donnée est transférée sur un noeud alors au moins un job doit être exécuté sur ce noeud:
$$t_{i,j} \iff \sum_{k=0}^{T_i - 1} {\Large\mathbb{1}}_{(jn_{i,k} = j)} > 0 \quad\quad \forall i \in [0,D-1], \forall j \in [0,N-1] $$ 
7. Chaque donnée est transférée au moins une fois:
$$\sum_{j = 0}^{N-1}t_{i,j} > 0 \quad\quad \forall i \in [0,D-1]$$ 
8. Lorsqu'un transfert a lieu vers un noeud, aucun autre transfert ne peut avoir lieu vers le même noeud en même temps:
$$ \sum_{i=0}^{D-1} {\Large\mathbb{1}}_{(s_{i,j}\leq t \land t < e_{i,j})} \leq 1 \quad\quad \forall j \in [0,N-1], \forall t \in Horizon$$
$$\iff Cumulative(s_{\cdot,j}, d_{\cdot,j}, e_{\cdot,j}, t_{\cdot,j}) \leq 1 \quad\quad \forall j \in [0,N-1]$$
9. Sur un noeud, il ne peut y avoir plus d'un job exécuté en même temps:
$$ \sum_{i=0}^{D-1}\sum_{k=0}^{T_i-1} {\Large\mathbb{1}}_{(jn_{i,k} = j \land js_{i,k}\leq t \land t < je_{i,k})} \leq 1 \quad\quad \forall j \in [0,N-1], \forall t \in Horizon$$
$$\iff DiffN(js, jn, jd, 1) \quad\quad \forall j \in [0,N-1]$$
10. Sur un noeud, la somme des temps d'exécution des jobs d'une donnée doit être supérieure, d'un facteur $\alpha$ $(\alpha=2)$, au temps de transfert:
$$\sum_{k=0}^{T_i-1} {\Large\mathbb{1}}_{(jn_{i,k} = j)}\times jd_{i,k} \ge \alpha \times (t_{i,j} \times d_{i,j})  \quad\quad \forall i \in [0,D-1], \forall j \in [0,N-1]$$

#### Contrainte de capacité de stockage <sup style="color:#0ca30c;font-weight:600;">● nouveau</sup>

Une fois transférée sur un noeud, une donnée y occupe de l'espace disque jusqu'à ce que toutes les taches de cette donnée affectés à ce noeud soient terminés (la copie peut alors être supprimée). L'espace disque de chaque noeud étant limité, la quantité de données présentes simultanément ne doit jamais dépasser sa capacité.

11. Date de libération d'une copie: elle ne peut être supprimée qu'une fois que toutes les taches de $i$ affectés à $j$ sont terminés (si aucun job de $i$ n'est affecté à $j$, la valeur plancher $s_{i,j}$ est neutre car $t_{i,j}=0$ dans ce cas):
$$ r_{i,j} = \max_{k=0}^{T_i-1} \Big( {\Large\mathbb{1}}_{(jn_{i,k} = j)} \times je_{i,k} \;+\; {\Large\mathbb{1}}_{(jn_{i,k} \neq j)} \times s_{i,j} \Big) \quad\quad \forall i \in [0,D-1], \forall j \in [0,N-1] $$
12. Durée d'occupation du stockage, du début du transfert jusqu'à la libération:
$$ \delta_{i,j} = r_{i,j} - s_{i,j} \quad\quad \forall i \in [0,D-1], \forall j \in [0,N-1] $$
13. Sur un noeud, à tout instant, la somme des tailles des données présentes ne doit pas dépasser la capacité de stockage:
$$ \sum_{i=0}^{D-1} {\Large\mathbb{1}}_{(s_{i,j}\leq t \land t < r_{i,j})} \times S_i \leq M_j \quad\quad \forall j \in [0,N-1], \forall t \in Horizon$$
$$\iff Cumulative(s_{\cdot,j}, \delta_{\cdot,j}, r_{\cdot,j}, t_{\cdot,j} \times S_{\cdot}) \leq M_j \quad\quad \forall j \in [0,N-1]$$

_Remarque_ : le début d'occupation est pris égal à $s_{i,j}$ (début du transfert) plutôt que $e_{i,j}$ (fin du transfert), par hypothèse conservatrice — l'espace est réservé dès que le transfert commence. Ce mécanisme garantit aussi que toutes les répliques d'une donnée sont libérées au plus tard à la fin globale de son traitement: chaque noeud libère sa copie dès la fin de ses propres taches, et la fin globale correspond au maximum de ces libérations locales.

#### Bande passante partagée du master (proposition, non implémentée) <sup style="color:#0ca30c;font-weight:600;">● nouveau</sup>

Tous les transferts partent du master: sa bande passante sortante est donc une ressource unique partagée par l'ensemble des transferts en cours, quel que soit le noeud de destination. Contrairement aux contraintes précédentes, ceci change la nature de $d_{i,j}$: ce n'est plus une constante précalculée $\lceil S_i / B_j \rceil$ mais une variable liée au débit réellement alloué au transfert.

Nouveau paramètre:
- $B_M$ : bande passante totale disponible en sortie du master

Nouvelle variable, $\forall i \in [0,D-1], \forall j \in [0,N-1]$:
- $\beta_{i,j}$ : débit alloué au transfert de $i$ vers $j$, $dom(\beta_{i,j}) = (0, B_j]$

14. Le débit alloué à un transfert doit permettre d'écouler toute la donnée pendant sa durée:
$$ d_{i,j} \times \beta_{i,j} \ge S_i \quad\quad \forall i \in [0,D-1], \forall j \in [0,N-1] $$
15. À tout instant, la somme des débits des transferts actifs (tous noeuds confondus) ne peut dépasser la bande passante du master:
$$ \sum_{i=0}^{D-1}\sum_{j=0}^{N-1} {\Large\mathbb{1}}_{(s_{i,j}\leq t \land t < e_{i,j})} \times \beta_{i,j} \leq B_M \quad\quad \forall t \in Horizon$$
$$\iff Cumulative(s_{\cdot,\cdot}, d_{\cdot,\cdot}, t_{\cdot,\cdot} \times \beta_{\cdot,\cdot}, B_M)$$

_Remarque_ : un transfert peut donc être ralenti (durée allongée) si le master est déjà occupé par d'autres transferts au même moment — plus fidèle à la réalité qu'un simple contrôle d'admission à débit fixe, mais transforme $d_{i,j}$ en variable, ce qui impacterait aussi la contrainte 10 (ratio transfert/exécution) et l'objectif, qui utilisent actuellement $d_{i,j}$ comme une constante.

### Objectif

Minimiser la somme des _flow times_ par données.
$$Minimize \sum_{i=0}^{D-1} \max_{k=0}^{T_i-1}(e_{i,k} - A_i) $$


### The DiffN model
In the DiffN model we will change the modelisation 

so far the task are modeled as follows:
* JobNodes define where the task is assigned
* jobStarted is for the starting time of the task
* and each of those created as many task we have $\times$ the nember of nodes 

We will change this to, for each nodes, for each job, we create 2 variabales only 
* one to represete the number of task of data $i$ that will be assigned to the node $j$
* another variable is to know when thoses task will startes 

by this we will reduice the number of variable in our model.


#### Un exemple de solution
```mermaid
gantt
    title A Gantt Diagram
    dateFormat X
    axisFormat %s
	section Node 0
		Data 1 : done, 10, 147
		Job 1-7 : active, 147, 232
		Job 1-10 : active, 232, 317
	section Node 1
		Data 0 : done, 81, 435
		Job 0-4 : active, 435, 561
		Data 1 : done, 10, 81
		Job 1-0 : active, 144, 207
		Job 1-1 : active, 81, 144
		Job 1-8 : active, 207, 270
	section Node 2
		Data 0 : done, 27, 109
		Job 0-3 : active, 201, 375
		Job 0-5 : active, 375, 549
		Data 1 : done, 10, 27
		Job 1-2 : active, 27, 114
		Job 1-4 : active, 114, 201
	section Node 3
		Data 1 : done, 10, 138
		Job 1-3 : active, 138, 220
		Job 1-6 : active, 220, 302
	section Node 4
		Data 0 : done, 37, 172
		Job 0-0 : active, 296, 420
		Job 0-1 : active, 172, 296
		Job 0-2 : active, 420, 544
		Data 1 : done, 10, 37
		Job 1-5 : active, 99, 161
		Job 1-9 : active, 37, 99
```

```mermaid
gantt
    title A Gantt Diagram
    dateFormat X
    axisFormat %s
	section Node 0
		Data 3 : done, 16, 85
		Job 3-0 : active, 85, 221
		Job 3-1 : active, 221, 357
		Job 3-2 : active, 357, 493
		Job 3-3 : active, 493, 629
	section Node 1
		Data 3 : done, 16, 52
		Job 3-4 : active, 52, 153
		Job 3-5 : active, 153, 254
		Job 3-6 : active, 254, 355
		Job 3-7 : active, 355, 456
		Job 3-8 : active, 456, 557
	section Node 2
	section Node 3
	section Node 4
		Data 1 : done, 10, 12
		Job 1-0 : active, 12, 13
		Job 1-1 : active, 13, 14
		Job 1-2 : active, 14, 15
		Job 1-3 : active, 15, 16
		Job 1-4 : active, 16, 17
		Job 1-5 : active, 17, 18
		Data 2 : done, 13, 16
		Job 2-0 : active, 18, 30
		Job 2-1 : active, 30, 42
		Data 3 : done, 16, 18
		Job 3-9 : active, 206, 305
		Job 3-10 : active, 305, 404
		Job 3-11 : active, 404, 503
		Job 3-12 : active, 503, 602
		Data 4 : done, 29, 86
		Job 4-0 : active, 86, 98
		Job 4-1 : active, 98, 110
		Job 4-2 : active, 110, 122
		Job 4-3 : active, 122, 134
		Job 4-4 : active, 134, 146
		Job 4-5 : active, 146, 158
		Job 4-6 : active, 158, 170
		Job 4-7 : active, 170, 182
		Job 4-8 : active, 182, 194
		Job 4-9 : active, 194, 206
	section Node 5
		Data 0 : done, 16, 43
		Job 0-0 : active, 43, 44
		Job 0-1 : active, 44, 45
		Job 0-2 : active, 45, 46
		Job 0-3 : active, 46, 47
		Job 0-4 : active, 47, 48
		Job 0-5 : active, 48, 49
		Job 0-6 : active, 49, 50
		Job 0-7 : active, 50, 51
		Job 0-8 : active, 51, 52
		Job 0-9 : active, 52, 53
		Job 0-10 : active, 53, 54
		Job 0-11 : active, 54, 55
		Job 0-12 : active, 55, 56
		Job 0-13 : active, 56, 57
		Job 0-14 : active, 57, 58
		Data 1 : done, 10, 12
		Job 1-6 : active, 12, 13
		Job 1-7 : active, 13, 14
		Job 1-8 : active, 14, 15
		Job 1-9 : active, 15, 16
		Job 1-10 : active, 16, 17
		Job 1-11 : active, 17, 18
		Job 1-12 : active, 18, 19
		Data 2 : done, 13, 16
		Job 2-2 : active, 19, 35
		Data 3 : done, 96, 98
		Job 3-13 : active, 208, 337
		Job 3-14 : active, 337, 466
		Job 3-15 : active, 466, 595
		Data 4 : done, 43, 96
		Job 4-10 : active, 96, 112
		Job 4-11 : active, 112, 128
		Job 4-12 : active, 128, 144
		Job 4-13 : active, 144, 160
		Job 4-14 : active, 160, 176
		Job 4-15 : active, 176, 192
		Job 4-16 : active, 192, 208
	section Node 6
		Data 0 : done, 10, 42
		Job 0-15 : active, 42, 50
		Job 0-16 : active, 50, 58
		Data 4 : done, 42, 105
		Job 4-17 : active, 105, 186
	section Node 7
		Data 0 : done, 12, 47
		Job 0-17 : active, 47, 54
		Data 1 : done, 10, 12
		Job 1-13 : active, 12, 19
		Data 3 : done, 47, 49
		Job 3-16 : active, 54, 623
```

