package com.smartpatch.panel.service;

/** Three corresponding, non-collinear percentage-coordinate control points. */
public final class CadAffineTransform {
    private final double[] x;
    private final double[] y;

    public CadAffineTransform(double[][] anchors) {
        this(anchors, true);
    }

    CadAffineTransform(double[][] anchors, boolean manual) {
        if (anchors.length != 3) throw new IllegalArgumentException("请提供三组配准控制点");
        for (double[] row : anchors) {
            if (row.length != 4) throw new IllegalArgumentException("每组控制点需要源 X/Y 和主图 X/Y");
            for (double n : row) if (!Double.isFinite(n) || manual && (n < 0 || n > 100)) throw new IllegalArgumentException("控制点必须在图纸内");
        }
        x = solve(anchors, 2);
        y = solve(anchors, 3);
        if (Math.abs(x[0] * y[1] - x[1] * y[0]) < 1e-8) throw new IllegalArgumentException("主图控制点不能共线");
    }

    private double[] solve(double[][] points, int target) {
        double[][] m = new double[3][4];
        for (int i = 0; i < 3; i++) m[i] = new double[]{points[i][0], points[i][1], 1, points[i][target]};
        for (int i = 0; i < 3; i++) {
            int pivot = i;
            for (int j = i + 1; j < 3; j++) if (Math.abs(m[j][i]) > Math.abs(m[pivot][i])) pivot = j;
            double[] swap = m[i]; m[i] = m[pivot]; m[pivot] = swap;
            if (Math.abs(m[i][i]) < 1e-8) throw new IllegalArgumentException("源图控制点不能共线");
            double divisor = m[i][i];
            for (int k = i; k < 4; k++) m[i][k] /= divisor;
            for (int j = 0; j < 3; j++) if (j != i) {
                double factor = m[j][i];
                for (int k = i; k < 4; k++) m[j][k] -= factor * m[i][k];
            }
        }
        return new double[]{m[0][3], m[1][3], m[2][3]};
    }

    public double[] apply(double sourceX, double sourceY) {
        return inSheet(project(sourceX, sourceY));
    }

    double[] project(double sourceX, double sourceY) {
        return new double[]{x[0] * sourceX + x[1] * sourceY + x[2], y[0] * sourceX + y[1] * sourceY + y[2]};
    }

    double[] inverse(double targetX, double targetY) {
        double a = targetX - x[2], b = targetY - y[2];
        double determinant = x[0] * y[1] - x[1] * y[0];
        return new double[]{(y[1] * a - x[1] * b) / determinant, (x[0] * b - y[0] * a) / determinant};
    }

    static double[] inSheet(double[] coordinate) {
        double a = coordinate[0], b = coordinate[1];
        if (!Double.isFinite(a) || !Double.isFinite(b) || a < -1e-6 || b < -1e-6 || a > 100.000001 || b > 100.000001) {
            throw new IllegalArgumentException("配准结果超出主图，请检查控制点或逐点调整");
        }
        return new double[]{Math.max(0, Math.min(100, a)), Math.max(0, Math.min(100, b))};
    }
}
