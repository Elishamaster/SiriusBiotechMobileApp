"""Overlapping topic groups for the tags accepted by the RuBERT classifier."""
import json
from functools import lru_cache
from pathlib import Path

class TopicClusters:
    def __init__(self, tags, groups):
        self.groups = {}
        self.by_tag = {tag: [] for tag in tags}
        for group in groups:
            key, label, members = group["id"], group["label"], group["tags"]
            if not key or key in self.groups or not label.strip():
                raise ValueError(f"Invalid or duplicate cluster: {key}")
            if not isinstance(members, list) or not members or len(members) != len(set(members)):
                raise ValueError(f"Invalid cluster members: {key}")
            self.groups[key] = group
            for tag in members:
                if tag not in self.by_tag:
                    raise ValueError(f"Unknown tag {tag} in cluster {key}")
                self.by_tag[tag].append(key)
        missing = [tag for tag, keys in self.by_tag.items() if not keys]
        if missing:
            raise ValueError(f"Tags without clusters: {missing}")

    def group(self, tags):
        """Keep tag order by model score. Do not propagate links transitively."""
        result = {}
        for tag in dict.fromkeys(tags):
            for key in self.by_tag[tag]:
                if key not in result:
                    result[key] = {"id": key, "label": self.groups[key]["label"], "tags": []}
                result[key]["tags"].append(tag)
        return list(result.values())


@lru_cache(maxsize=1)
def load_clusters(tags):
    path = Path(__file__).with_name("clusters.json")
    return TopicClusters(tags, json.loads(path.read_text(encoding="utf-8")))
