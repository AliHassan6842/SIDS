import argparse
import json
import logging
from pathlib import Path
from typing import Any

import torch
from ultralytics import YOLO

logging.basicConfig(level=logging.INFO, format="%(asctime)s - %(levelname)s - %(message)s")
logger = logging.getLogger(__name__)

DEFAULT_AUGMENTATIONS: dict[str, float | int] = {
    "mosaic": 1.0,
    "close_mosaic": 10,
    "hsv_h": 0.015,
    "hsv_s": 0.7,
    "hsv_v": 0.4,
    "scale": 0.5,
    "degrees": 15.0,
    "translate": 0.1,
    "fliplr": 0.5,
    "flipud": 0.0,
    "mixup": 0.0,
    "copy_paste": 0.0,
}


def resolve_device(device: str) -> str:
    if device in {"", "auto"}:
        return "0" if torch.cuda.is_available() else "cpu"
    return device


def load_training_config(config_path: Path) -> dict[str, Any]:
    raw = json.loads(config_path.read_text(encoding="utf-8"))
    training = dict(raw.get("training", {}))
    augmentations = {**DEFAULT_AUGMENTATIONS, **dict(training.pop("augmentations", {}))}
    return {**training, "augmentations": augmentations, "seed_default": raw.get("seed", 20260823)}


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    pre_parser = argparse.ArgumentParser(add_help=False)
    pre_parser.add_argument("--config", type=Path, default=None)
    pre_args, _ = pre_parser.parse_known_args(argv)

    cfg: dict[str, Any] = {}
    if pre_args.config is not None:
        cfg = load_training_config(pre_args.config)
    augs: dict[str, Any] = {**DEFAULT_AUGMENTATIONS, **cfg.get("augmentations", {})}

    parser = argparse.ArgumentParser(description="Train YOLO for Pest Detection")
    parser.add_argument("--config", type=Path, default=pre_args.config, help="Optional JSON training config")
    parser.add_argument(
        "--data",
        type=str,
        default=cfg.get("data"),
        required="data" not in cfg,
        help="Path to the dataset config file (YAML)",
    )
    parser.add_argument("--model", type=str, default=cfg.get("model", "yolo11n.pt"), help="Starting checkpoint")
    parser.add_argument("--epochs", type=int, default=int(cfg.get("epochs", 60)), help="Number of epochs")
    parser.add_argument("--batch", type=int, default=int(cfg.get("batch", 16)), help="Batch size")
    parser.add_argument("--imgsz", type=int, default=int(cfg.get("imgsz", 640)), help="Input image size")
    parser.add_argument("--device", type=str, default=str(cfg.get("device", "auto")), help="Device: auto, 0, cpu, mps")
    parser.add_argument("--workers", type=int, default=int(cfg.get("workers", 4)), help="Dataloader workers")
    parser.add_argument(
        "--seed", type=int, default=int(cfg.get("seed", cfg.get("seed_default", 20260823))), help="Random seed"
    )
    parser.add_argument(
        "--deterministic",
        action=argparse.BooleanOptionalAction,
        default=bool(cfg.get("deterministic", True)),
        help="Enable deterministic training",
    )
    parser.add_argument(
        "--cos-lr",
        action=argparse.BooleanOptionalAction,
        default=bool(cfg.get("cos_lr", True)),
        help="Use cosine learning-rate decay",
    )
    parser.add_argument("--patience", type=int, default=int(cfg.get("patience", 20)), help="Early stopping patience")
    parser.add_argument("--lr0", type=float, default=float(cfg.get("lr0", 0.01)), help="Initial learning rate")
    parser.add_argument("--lrf", type=float, default=float(cfg.get("lrf", 0.01)), help="Final learning rate factor")
    parser.add_argument("--freeze", type=int, default=cfg.get("freeze"), help="Optional number of backbone layers to freeze")
    parser.add_argument("--project", type=str, default=str(cfg.get("project", "ml/runs/detect")), help="Save project dir")
    parser.add_argument("--name", type=str, default=str(cfg.get("name", "train")), help="Run name")
    parser.add_argument("--exist-ok", action="store_true", default=bool(cfg.get("exist_ok", False)), help="Allow existing run dir")
    parser.add_argument(
        "--plots",
        action=argparse.BooleanOptionalAction,
        default=bool(cfg.get("plots", True)),
        help="Generate Ultralytics training plots",
    )
    parser.add_argument("--resume", action="store_true", help="Resume training from last checkpoint")
    parser.add_argument("--report", type=Path, default=None, help="Optional path to write JSON training summary")

    # Realistic agricultural camera augmentation parameters
    parser.add_argument("--mosaic", type=float, default=float(augs["mosaic"]), help="Mosaic augmentation probability")
    parser.add_argument("--close-mosaic", type=int, default=int(augs["close_mosaic"]), help="Disable mosaic in last N epochs")
    parser.add_argument("--hsv-h", type=float, default=float(augs["hsv_h"]), help="HSV hue augmentation fraction")
    parser.add_argument("--hsv-s", type=float, default=float(augs["hsv_s"]), help="HSV saturation augmentation fraction")
    parser.add_argument("--hsv-v", type=float, default=float(augs["hsv_v"]), help="HSV value/brightness augmentation fraction")
    parser.add_argument("--scale", type=float, default=float(augs["scale"]), help="Random scale gain")
    parser.add_argument("--degrees", type=float, default=float(augs["degrees"]), help="Random rotation degrees (+/-)")
    parser.add_argument("--translate", type=float, default=float(augs["translate"]), help="Random translation fraction")
    parser.add_argument("--fliplr", type=float, default=float(augs["fliplr"]), help="Horizontal flip probability")
    parser.add_argument("--flipud", type=float, default=float(augs["flipud"]), help="Vertical flip probability")
    parser.add_argument("--mixup", type=float, default=float(augs["mixup"]), help="Mixup augmentation probability")
    parser.add_argument("--copy-paste", type=float, default=float(augs["copy_paste"]), help="Copy-paste augmentation probability")
    return parser.parse_args(argv)


def train(
    data_path: str,
    model_name: str = "yolo11n.pt",
    epochs: int = 60,
    batch: int = 16,
    imgsz: int = 640,
    device: str = "auto",
    project: str = "runs/detect",
    name: str = "train",
    resume: bool = False,
    workers: int = 4,
    seed: int = 20260823,
    deterministic: bool = True,
    cos_lr: bool = True,
    patience: int = 20,
    lr0: float = 0.01,
    lrf: float = 0.01,
    freeze: int | None = None,
    exist_ok: bool = False,
    plots: bool = True,
    mosaic: float = DEFAULT_AUGMENTATIONS["mosaic"],
    close_mosaic: int = int(DEFAULT_AUGMENTATIONS["close_mosaic"]),
    hsv_h: float = DEFAULT_AUGMENTATIONS["hsv_h"],
    hsv_s: float = DEFAULT_AUGMENTATIONS["hsv_s"],
    hsv_v: float = DEFAULT_AUGMENTATIONS["hsv_v"],
    scale: float = DEFAULT_AUGMENTATIONS["scale"],
    degrees: float = DEFAULT_AUGMENTATIONS["degrees"],
    translate: float = DEFAULT_AUGMENTATIONS["translate"],
    fliplr: float = DEFAULT_AUGMENTATIONS["fliplr"],
    flipud: float = DEFAULT_AUGMENTATIONS["flipud"],
    mixup: float = DEFAULT_AUGMENTATIONS["mixup"],
    copy_paste: float = DEFAULT_AUGMENTATIONS["copy_paste"],
) -> Any:
    """Train a YOLO pest detector with explicit resolution and augmentation controls."""
    resolved_device = resolve_device(device)
    if resolved_device == "cpu" and workers > 0:
        logger.info("CPU mode detected; keeping requested workers=%s (set --workers 0 on Windows CPU if needed).", workers)

    if resume:
        logger.info("Resuming training from %s", model_name)
    else:
        logger.info("Starting new training with %s", model_name)

    model = YOLO(model_name)
    train_kwargs: dict[str, Any] = {
        "data": data_path,
        "epochs": epochs,
        "batch": batch,
        "imgsz": imgsz,
        "device": resolved_device,
        "workers": workers,
        "seed": seed,
        "deterministic": deterministic,
        "cos_lr": cos_lr,
        "patience": patience,
        "lr0": lr0,
        "lrf": lrf,
        "project": project,
        "name": name,
        "exist_ok": exist_ok,
        "plots": plots,
        "resume": resume,
        "mosaic": mosaic,
        "close_mosaic": close_mosaic,
        "hsv_h": hsv_h,
        "hsv_s": hsv_s,
        "hsv_v": hsv_v,
        "scale": scale,
        "degrees": degrees,
        "translate": translate,
        "fliplr": fliplr,
        "flipud": flipud,
        "mixup": mixup,
        "copy_paste": copy_paste,
    }
    if freeze is not None:
        train_kwargs["freeze"] = freeze

    logger.info("Training parameters: %s", json.dumps(train_kwargs, sort_keys=True))
    results = model.train(**train_kwargs)
    logger.info("Training complete.")
    return results


def main() -> None:
    args = parse_args()
    results = train(
        data_path=args.data,
        model_name=args.model,
        epochs=args.epochs,
        batch=args.batch,
        imgsz=args.imgsz,
        device=args.device,
        project=args.project,
        name=args.name,
        resume=args.resume,
        workers=args.workers,
        seed=args.seed,
        deterministic=args.deterministic,
        cos_lr=args.cos_lr,
        patience=args.patience,
        lr0=args.lr0,
        lrf=args.lrf,
        freeze=args.freeze,
        exist_ok=args.exist_ok,
        plots=args.plots,
        mosaic=args.mosaic,
        close_mosaic=args.close_mosaic,
        hsv_h=args.hsv_h,
        hsv_s=args.hsv_s,
        hsv_v=args.hsv_v,
        scale=args.scale,
        degrees=args.degrees,
        translate=args.translate,
        fliplr=args.fliplr,
        flipud=args.flipud,
        mixup=args.mixup,
        copy_paste=args.copy_paste,
    )
    if args.report is not None:
        save_dir = Path(getattr(results, "save_dir", Path(args.project) / args.name))
        summary = {
            "schema_version": 1,
            "data": args.data,
            "model": args.model,
            "imgsz": args.imgsz,
            "epochs": args.epochs,
            "batch": args.batch,
            "device": resolve_device(args.device),
            "save_dir": str(save_dir),
            "best_weights": str(save_dir / "weights" / "best.pt"),
            "results_dict": getattr(results, "results_dict", {}),
        }
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
