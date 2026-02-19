import json
import matplotlib.pyplot as plt
import matplotlib.patches as mpatches
from matplotlib.collections import PatchCollection
from matplotlib.ticker import MaxNLocator

# Load the solution data
with open('sol20-50-797.json', 'r') as f:
    data = json.load(f)

# Extract data
transfer_start = data['transfer_start']
transfer_end = data['transfer_end']
transfer_height = data['transfer_height']
work_start = data['work_start']
work_end = data['work_end']
work_height = data['work_height']

# Number of nodes
num_nodes = len(transfer_start)
num_data = len(transfer_start[0]) if transfer_start else 0
num_job = len(work_start[0][0]) if transfer_start else 0

# for each node, create rectangles for transfer and work stages
transfer_patches = []
work_patches = []

# one color per data/job, there can be more colors than needed
colors = plt.cm.get_cmap('hsv', max(num_data, num_job))


for i in range(num_nodes):
    for j in range(num_data):
        if transfer_height[i][j] > 0:
            # Transfer stage rectangle
            transfer_rect = mpatches.Rectangle(
                (transfer_start[i][j], i - 0.9),
                transfer_end[i][j] - transfer_start[i][j],
                transfer_height[i][j] * 0.4,
                facecolor=colors(j),
                edgecolor='black',
                hatch='//',
                alpha=0.8,
            )
            transfer_patches.append(transfer_rect)

        for k in range(num_job):
            if work_height[i][j][k] > 0:
                # Work stage rectangle
                work_rect = mpatches.Rectangle(
                    (work_start[i][j][k], i - 0.5),
                    work_end[i][j][k] - work_start[i][j][k],
                    work_height[i][j][k] * 0.4,
                    hatch='+',
                    color=colors(j),
                    alpha=0.8
                )
                work_patches.append(work_rect)

# Create figure and axis
fig, ax = plt.subplots(figsize=(10, 6)) 
# Add transfer patches
transfer_collection = PatchCollection(transfer_patches, match_original=True)
ax.add_collection(transfer_collection)
# Add work patches
work_collection = PatchCollection(work_patches, match_original=True)
ax.add_collection(work_collection)
# Set axis limits
ax.set_xlim(0, max(max(work_end[i][j][k]*work_height[i][j][k] for k in range(num_job) for j in range(num_data)) for i in range(num_nodes)) * 1.1)
ax.set_ylim(-1, num_nodes)
# Set labels and title
ax.set_xlabel('Time')
ax.set_ylabel('Nodes')
ax.yaxis.set_major_locator(MaxNLocator(integer=True))
#ax.set_yticklabels(range(num_nodes+1))
ax.set_title(f'{num_data} Data on {num_nodes} Nodes')
# Show grid
ax.grid(True)
# Show plot
plt.savefig('solution_plot.png', dpi=300)
plt.show()
plt.close()