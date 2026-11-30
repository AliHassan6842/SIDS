"""Train a bounded four-way model with an internal, never-emitted unknown class."""

from __future__ import annotations

import argparse
import copy
import hashlib
import json
import platform
import random
import time
from pathlib import Path
from typing import Any

import numpy as np
import torch
import torchvision
from PIL import Image
from torch import nn
from torch.utils.data import DataLoader, Dataset, WeightedRandomSampler
from torchvision import datasets, transforms
from torchvision.models import MobileNet_V3_Small_Weights, mobilenet_v3_small


CLASSES = ["beetle", "grasshopper", "mosquito", "unknown-insect"]


def set_seed(seed: int) -> None:
    random.seed(seed)
    np.random.seed(seed)
    torch.manual_seed(seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(seed)
    torch.use_deterministic_algorithms(True, warn_only=True)


def resolve_device(requested: str) -> torch.device:
    if requested == "auto":
        return torch.device("cuda" if torch.cuda.is_available() else "cpu")
    return torch.device(requested)


def transform(image_size: int, train: bool) -> transforms.Compose:
    if train:
        operations: list[Any] = [
            transforms.RandomResizedCrop((image_size, image_size), scale=(0.75, 1.0)),
            transforms.RandomHorizontalFlip(),
            transforms.RandomVerticalFlip(p=0.1),
            transforms.RandomRotation(15),
            transforms.ColorJitter(brightness=0.2, contrast=0.2, saturation=0.2, hue=0.03),
        ]
    else:
        operations = [transforms.Resize((image_size, image_size))]
    operations.extend(
        [
            transforms.ToTensor(),
            transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
        ]
    )
    return transforms.Compose(operations)


class OpenSetDataset(Dataset):
    def __init__(self, known_root: Path, unknown_root: Path, image_size: int, train: bool):
        known = datasets.ImageFolder(known_root)
        if known.classes != CLASSES[:3]:
            raise ValueError(f"Unexpected known classes: {known.classes}")
        self.samples = [(Path(path), label) for path, label in known.samples]
        self.samples.extend(
            (path, 3)
            for path in sorted(unknown_root.rglob("*"))
            if path.suffix.lower() in {".jpg", ".jpeg", ".png"}
        )
        self.transform = transform(image_size, train)
        self.targets = [label for _, label in self.samples]

    def __len__(self) -> int:
        return len(self.samples)

    def __getitem__(self, index: int) -> tuple[torch.Tensor, int]:
        path, label = self.samples[index]
        with Image.open(path) as source:
            image = self.transform(source.convert("RGB"))
        return image, label


def load_crop_category_metadata(data_dir: Path, crop_metadata_path: Path | None) -> dict[str, Any]:
    candidate = crop_metadata_path
    if candidate is None:
        prepared_meta = data_dir / "crop-metadata.json"
        if prepared_meta.is_file():
            candidate = prepared_meta
    if candidate is None or not candidate.is_file():
        return {}
    raw = json.loads(candidate.read_text(encoding="utf-8"))
    if "crop_category_metadata" in raw:
        return dict(raw["crop_category_metadata"])
    if "classes" in raw and isinstance(raw["classes"], dict):
        return dict(raw["classes"])
    return {}


def build_model(
    initial_checkpoint: Path | None,
    pretrained: bool,
    unfreeze_backbone_blocks: int,
) -> nn.Module:
    if initial_checkpoint is not None:
        prior = torch.load(initial_checkpoint, map_location="cpu", weights_only=True)
        model = mobilenet_v3_small(weights=None)
        model.classifier[-1] = nn.Linear(model.classifier[-1].in_features, len(CLASSES))
        prior_state = prior["state_dict"]
        compatible = {key: value for key, value in prior_state.items() if not key.startswith("classifier.3")}
        model.load_state_dict(compatible, strict=False)
        if "classifier.3.weight" in prior_state and prior_state["classifier.3.weight"].shape[0] >= 3:
            with torch.no_grad():
                rows = min(len(CLASSES), prior_state["classifier.3.weight"].shape[0])
                model.classifier[-1].weight[:rows].copy_(prior_state["classifier.3.weight"][:rows])
                model.classifier[-1].bias[:rows].copy_(prior_state["classifier.3.bias"][:rows])
    else:
        weights = MobileNet_V3_Small_Weights.DEFAULT if pretrained else None
        model = mobilenet_v3_small(weights=weights)
        model.classifier[-1] = nn.Linear(model.classifier[-1].in_features, len(CLASSES))

    for parameter in model.features.parameters():
        parameter.requires_grad = False
    if unfreeze_backbone_blocks < 0:
        for parameter in model.features.parameters():
            parameter.requires_grad = True
    elif unfreeze_backbone_blocks > 0:
        blocks = list(model.features.children())
        for block in blocks[-unfreeze_backbone_blocks:]:
            for parameter in block.parameters():
                parameter.requires_grad = True
    return model


def metrics(expected: list[int], predicted: list[int]) -> dict:
    matrix = [[0 for _ in CLASSES] for _ in CLASSES]
    for target, output in zip(expected, predicted):
        matrix[target][output] += 1
    per_class, f1s = {}, []
    for index, class_name in enumerate(CLASSES):
        tp = matrix[index][index]
        fp = sum(matrix[row][index] for row in range(len(CLASSES)) if row != index)
        fn = sum(matrix[index][column] for column in range(len(CLASSES)) if column != index)
        precision = tp / (tp + fp) if tp + fp else 0.0
        recall = tp / (tp + fn) if tp + fn else 0.0
        f1 = 2 * precision * recall / (precision + recall) if precision + recall else 0.0
        f1s.append(f1)
        per_class[class_name] = {"precision": precision, "recall": recall, "f1": f1, "support": sum(matrix[index])}
    present_f1s = [per_class[CLASSES[idx]]["f1"] for idx in sorted(set(expected)) if idx < len(CLASSES)]
    return {
        "accuracy": sum(matrix[index][index] for index in range(len(CLASSES))) / len(expected),
        "macro_f1": sum(present_f1s) / len(present_f1s) if present_f1s else 0.0,
        "per_class": per_class,
        "confusion_matrix": matrix,
    }


def evaluate(model: nn.Module, loader: DataLoader, criterion: nn.Module, device: torch.device) -> dict:
    model.eval()
    expected, predicted, loss_total = [], [], 0.0
    with torch.inference_mode():
        for images, targets in loader:
            images = images.to(device)
            targets = targets.to(device)
            logits = model(images)
            loss_total += float(criterion(logits, targets).item()) * len(targets)
            expected.extend(targets.cpu().tolist())
            predicted.extend(logits.argmax(dim=1).cpu().tolist())
    return {"loss": loss_total / len(expected), **metrics(expected, predicted)}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--data", type=Path, required=True)
    parser.add_argument("--initial-checkpoint", type=Path, default=None)
    parser.add_argument("--crop-metadata", type=Path, default=None)
    parser.add_argument("--dataset-version", type=str, default="sids-general-insect-classification-v2.0")
    parser.add_argument("--run-dir", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    parser.add_argument("--epochs", type=int, default=20)
    parser.add_argument("--batch-size", type=int, default=32)
    parser.add_argument("--image-size", type=int, default=224)
    parser.add_argument("--learning-rate", type=float, default=3e-4)
    parser.add_argument("--unfreeze-backbone-blocks", type=int, default=3)
    parser.add_argument("--label-smoothing", type=float, default=0.05)
    parser.add_argument("--num-workers", type=int, default=0)
    parser.add_argument("--device", type=str, default="auto")
    parser.add_argument("--no-pretrained", action="store_true")
    parser.add_argument("--seed", type=int, default=20260826)
    args = parser.parse_args()
    if args.run_dir.exists() or args.report.exists():
        raise FileExistsError("Refusing to overwrite an existing run or report")
    set_seed(args.seed)
    device = resolve_device(args.device)
    args.run_dir.mkdir(parents=True)

    crop_category_metadata = load_crop_category_metadata(args.data, args.crop_metadata)
    train_data = OpenSetDataset(args.data / "train", args.data / "unknown/train", args.image_size, True)
    validation_data = OpenSetDataset(args.data / "val", args.data / "unknown/calibration", args.image_size, False)
    class_counts = np.bincount(train_data.targets, minlength=len(CLASSES))
    sample_weights = [1.0 / max(1, class_counts[target]) for target in train_data.targets]
    generator = torch.Generator().manual_seed(args.seed)
    sampler = WeightedRandomSampler(sample_weights, len(train_data), replacement=True, generator=generator)
    pin_memory = device.type == "cuda"
    train_loader = DataLoader(
        train_data, batch_size=args.batch_size, sampler=sampler, num_workers=args.num_workers, pin_memory=pin_memory
    )
    validation_loader = DataLoader(
        validation_data, batch_size=args.batch_size, shuffle=False, num_workers=args.num_workers, pin_memory=pin_memory
    )

    model = build_model(
        initial_checkpoint=args.initial_checkpoint,
        pretrained=not args.no_pretrained,
        unfreeze_backbone_blocks=args.unfreeze_backbone_blocks,
    ).to(device)

    backbone_params = [p for p in model.features.parameters() if p.requires_grad]
    head_params = [p for p in model.classifier.parameters() if p.requires_grad]
    param_groups = []
    if backbone_params:
        param_groups.append({"params": backbone_params, "lr": args.learning_rate * 0.2})
    if head_params:
        param_groups.append({"params": head_params, "lr": args.learning_rate})

    criterion = nn.CrossEntropyLoss(label_smoothing=args.label_smoothing)
    optimizer = torch.optim.AdamW(param_groups, weight_decay=1e-4)
    scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=max(1, args.epochs))

    best_f1, best_state, history = -1.0, None, []
    started = time.perf_counter()
    for epoch in range(1, args.epochs + 1):
        model.train()
        if not backbone_params:
            model.features.eval()
        expected, predicted, loss_total = [], [], 0.0
        for images, targets in train_loader:
            images = images.to(device)
            targets = targets.to(device)
            optimizer.zero_grad(set_to_none=True)
            logits = model(images)
            loss = criterion(logits, targets)
            loss.backward()
            optimizer.step()
            loss_total += float(loss.item()) * len(targets)
            expected.extend(targets.cpu().tolist())
            predicted.extend(logits.argmax(dim=1).cpu().tolist())
        scheduler.step()
        validation = evaluate(model, validation_loader, criterion, device)
        row = {
            "epoch": epoch,
            "train_loss": loss_total / len(expected),
            "train_macro_f1": metrics(expected, predicted)["macro_f1"],
            "validation_loss": validation["loss"],
            "validation_macro_f1": validation["macro_f1"],
        }
        history.append(row)
        print(json.dumps(row), flush=True)
        if validation["macro_f1"] > best_f1:
            best_f1 = validation["macro_f1"]
            best_state = {key: value.detach().cpu().clone() for key, value in model.state_dict().items()}
    if best_state is None:
        raise RuntimeError("Training produced no checkpoint")
    checkpoint = args.run_dir / "best.pt"
    torch.save(
        {
            "model": "mobilenet_v3_small",
            "classes": CLASSES,
            "image_size": args.image_size,
            "state_dict": best_state,
            "internal_unknown_index": 3,
            "dataset_version": args.dataset_version,
            "crop_category_metadata": crop_category_metadata,
        },
        checkpoint,
    )
    report = {
        "schema_version": 1,
        "status": "OPEN_SET_CANDIDATE_NOT_TESTED_NOT_PROMOTED",
        "dataset_version": args.dataset_version,
        "classes": CLASSES,
        "internal_unknown_index": 3,
        "crop_category_metadata": crop_category_metadata,
        "seed": args.seed,
        "device": str(device),
        "epochs": args.epochs,
        "image_size": args.image_size,
        "batch_size": args.batch_size,
        "learning_rate": args.learning_rate,
        "unfreeze_backbone_blocks": args.unfreeze_backbone_blocks,
        "label_smoothing": args.label_smoothing,
        "elapsed_seconds": time.perf_counter() - started,
        "history": history,
        "best_validation_macro_f1": best_f1,
        "checkpoint": str(checkpoint),
        "checkpoint_bytes": checkpoint.stat().st_size,
        "checkpoint_sha256": hashlib.sha256(checkpoint.read_bytes()).hexdigest(),
        "test_data_read": False,
        "environment": {
            "python": platform.python_version(),
            "torch": torch.__version__,
            "torchvision": torchvision.__version__,
        },
    }
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"best_validation_macro_f1": best_f1, "test_data_read": False}), flush=True)


if __name__ == "__main__":
    main()
