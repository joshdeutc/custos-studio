import React from "react";

interface CustosLogoProps {
  className?: string;
  size?: number;
}

export function CustosLogo({ className = "", size = 34 }: CustosLogoProps) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 108 108"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      className={className}
      aria-hidden="true"
    >
      <defs>
        <linearGradient
          id="custosLockGrad"
          x1="37"
          y1="51"
          x2="71"
          y2="81"
          gradientUnits="userSpaceOnUse"
        >
          <stop stopColor="#F87171" />
          <stop offset="1" stopColor="#B91C1C" />
        </linearGradient>
      </defs>
      <rect
        width="108"
        height="108"
        rx="24"
        fill="#0A0A0C"
        stroke="#3F1D24"
        strokeWidth="2"
      />
      <path
        d="M44,52 L44,45 A10,10 0 0 1 64,45 L64,52"
        stroke="#EF4444"
        strokeWidth="7.5"
        strokeLinecap="round"
        fill="none"
      />
      <path
        d="M42,51 L66,51 A5,5 0 0 1 71,56 L71,76 A5,5 0 0 1 66,81 L42,81 A5,5 0 0 1 37,76 L37,56 A5,5 0 0 1 42,51 Z"
        fill="url(#custosLockGrad)"
      />
      <path
        d="M54,58 A4,4 0 1 0 54,66 A4,4 0 1 0 54,58 Z"
        fill="#0A0A0C"
      />
      <path d="M52,63 L56,63 L55,74 L53,74 Z" fill="#0A0A0C" />
    </svg>
  );
}
